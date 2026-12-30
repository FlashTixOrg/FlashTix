package ma.flashtix.waitingroom.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.flashtix.waitingroom.client.FlashSales;
import ma.flashtix.waitingroom.config.WaitingRoomProperties;
import ma.flashtix.waitingroom.web.dto.QueueStatsResponse;
import ma.flashtix.waitingroom.web.dto.QueueStatusResponse;
import ma.flashtix.waitingroom.web.dto.TokenValidationResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * File d'attente virtuelle par événement, entièrement dans Redis :
 * <ul>
 *   <li>file ordonnée : ZSET, score = numéro d'arrivée (INCR) ;</li>
 *   <li>inscription idempotente : rejoindre deux fois conserve la position ;</li>
 *   <li>admission par lots ({@code batchSize} toutes les {@code admissionInterval}) ;</li>
 *   <li>jeton d'entrée temporaire (HASH avec TTL), vérifié par Booking.</li>
 * </ul>
 */
@Service
public class WaitingRoomService {

    private static final Logger log = LoggerFactory.getLogger(WaitingRoomService.class);

    private final FlashSales flashSales;
    private final StringRedisTemplate redis;
    @SuppressWarnings("rawtypes")
    private final RedisScript<List> joinQueueScript;
    @SuppressWarnings("rawtypes")
    private final RedisScript<List> admitBatchScript;
    private final WaitingRoomProperties props;
    private final Clock clock;

    @SuppressWarnings("rawtypes")
    public WaitingRoomService(FlashSales flashSales,
                              StringRedisTemplate redis,
                              RedisScript<List> joinQueueScript,
                              RedisScript<List> admitBatchScript,
                              WaitingRoomProperties props,
                              Clock clock) {
        this.flashSales = flashSales;
        this.redis = redis;
        this.joinQueueScript = joinQueueScript;
        this.admitBatchScript = admitBatchScript;
        this.props = props;
        this.clock = clock;
    }

    /**
     * Inscrit le client en fin de file, ou renvoie sa situation actuelle s'il y est déjà.
     * Seules les ventes flash ouvertes ont une file.
     */
    public QueueStatusResponse join(long eventId, String clientId) {
        flashSales.requireOpen(eventId);
        List<?> result = redis.execute(joinQueueScript,
                List.of(QueueKeys.queue(eventId), QueueKeys.arrivalCounter(eventId),
                        QueueKeys.admitted(eventId, clientId), QueueKeys.ACTIVE_EVENTS),
                clientId, Long.toString(eventId));

        String outcome = String.valueOf(result.get(0));
        if ("ADMITTED".equals(outcome)) {
            return admittedStatus(eventId, String.valueOf(result.get(1)), false);
        }
        long rank = ((Number) result.get(2)).longValue();
        boolean joined = "JOINED".equals(outcome);
        if (joined) {
            log.debug("Client {} inscrit dans la file de l'événement {} (position {})", clientId, eventId, rank + 1);
        }
        return waitingStatus(eventId, rank + 1, joined);
    }

    /** Position actuelle, ou jeton d'entrée si le client a été admis. */
    public QueueStatusResponse status(long eventId, String clientId) {
        String token = redis.opsForValue().get(QueueKeys.admitted(eventId, clientId));
        if (token != null) {
            return admittedStatus(eventId, token, null);
        }
        Long rank = redis.opsForZSet().rank(QueueKeys.queue(eventId), clientId);
        if (rank != null) {
            return waitingStatus(eventId, rank + 1, null);
        }
        return new QueueStatusResponse(eventId, QueueState.NOT_IN_QUEUE, null, null, null, null, null);
    }

    /** Le client quitte la file, ou renonce à son jeton d'entrée. */
    public void leave(long eventId, String clientId) {
        redis.opsForZSet().remove(QueueKeys.queue(eventId), clientId);
        String admittedKey = QueueKeys.admitted(eventId, clientId);
        String token = redis.opsForValue().get(admittedKey);
        if (token != null) {
            redis.delete(List.of(admittedKey, QueueKeys.token(token)));
        }
    }

    /**
     * Vérification appelée par Booking avant une réservation : le jeton doit exister,
     * ne pas avoir expiré, et appartenir à ce client pour cet événement.
     */
    public TokenValidationResponse validateToken(String token, long eventId, String clientId) {
        Map<Object, Object> data = redis.opsForHash().entries(QueueKeys.token(token));
        if (data.isEmpty()) {
            return TokenValidationResponse.invalid("TOKEN_UNKNOWN_OR_EXPIRED");
        }
        long tokenEventId = Long.parseLong(String.valueOf(data.get("eventId")));
        String owner = String.valueOf(data.get("clientId"));
        Instant expiresAt = Instant.ofEpochMilli(Long.parseLong(String.valueOf(data.get("expiresAt"))));
        if (tokenEventId != eventId) {
            return TokenValidationResponse.invalid("TOKEN_FOR_ANOTHER_EVENT");
        }
        if (!owner.equals(clientId)) {
            return TokenValidationResponse.invalid("TOKEN_FOR_ANOTHER_CLIENT");
        }
        if (!expiresAt.isAfter(clock.instant())) {
            return TokenValidationResponse.invalid("TOKEN_UNKNOWN_OR_EXPIRED");
        }
        return new TokenValidationResponse(true, eventId, clientId, expiresAt, null);
    }

    public QueueStatsResponse stats(long eventId) {
        Long size = redis.opsForZSet().zCard(QueueKeys.queue(eventId));
        long waiting = size == null ? 0 : size;
        return new QueueStatsResponse(eventId, waiting, props.batchSize(),
                props.admissionInterval().toSeconds(), props.admissionsPerMinute(), estimateWaitSeconds(waiting));
    }

    /**
     * Admet un lot pour chaque événement ayant une file active. Le script Lua garantit
     * au plus un lot par intervalle et par événement, même avec plusieurs instances.
     *
     * @return nombre total de clients admis
     */
    public int admitNextBatches() {
        Set<String> events = redis.opsForSet().members(QueueKeys.ACTIVE_EVENTS);
        if (events == null || events.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (String event : events) {
            try {
                total += admitBatch(Long.parseLong(event));
            } catch (RuntimeException e) {
                log.error("Échec de l'admission pour l'événement {}", event, e);
            }
        }
        return total;
    }

    int admitBatch(long eventId) {
        long ttlMs = props.tokenTtl().toMillis();
        // Verrou d'intervalle un peu plus court que l'intervalle, pour absorber la gigue du planificateur.
        long throttleMs = Math.max(1, props.admissionInterval().toMillis() * 9 / 10);
        long expiresAt = clock.millis() + ttlMs;

        List<String> args = new ArrayList<>(7 + props.batchSize());
        args.add(Integer.toString(props.batchSize()));
        args.add(Long.toString(throttleMs));
        args.add(Long.toString(ttlMs));
        args.add(Long.toString(eventId));
        args.add(QueueKeys.TOKEN_PREFIX);
        args.add(QueueKeys.admittedPrefix(eventId));
        args.add(Long.toString(expiresAt));
        for (int i = 0; i < props.batchSize(); i++) {
            args.add(UUID.randomUUID().toString());
        }

        List<?> admitted = redis.execute(admitBatchScript,
                List.of(QueueKeys.queue(eventId), QueueKeys.admissionThrottle(eventId), QueueKeys.ACTIVE_EVENTS),
                args.toArray());
        int count = admitted == null ? 0 : admitted.size() / 2;
        if (count > 0) {
            log.info("Événement {} : {} client(s) admis", eventId, count);
        }
        return count;
    }

    /** Attente estimée pour la position donnée : nombre de lots à attendre × intervalle. */
    public long estimateWaitSeconds(long position) {
        if (position <= 0) {
            return 0;
        }
        long batchesAhead = (position + props.batchSize() - 1) / props.batchSize();
        return batchesAhead * props.admissionInterval().toSeconds();
    }

    private QueueStatusResponse waitingStatus(long eventId, long position, Boolean newlyJoined) {
        return new QueueStatusResponse(eventId, QueueState.WAITING, position, estimateWaitSeconds(position),
                null, null, newlyJoined);
    }

    private QueueStatusResponse admittedStatus(long eventId, String token, Boolean newlyJoined) {
        Object expiresAt = redis.opsForHash().get(QueueKeys.token(token), "expiresAt");
        Instant expiry = expiresAt == null ? null : Instant.ofEpochMilli(Long.parseLong(expiresAt.toString()));
        return new QueueStatusResponse(eventId, QueueState.ADMITTED, null, null, token, expiry, newlyJoined);
    }
}
