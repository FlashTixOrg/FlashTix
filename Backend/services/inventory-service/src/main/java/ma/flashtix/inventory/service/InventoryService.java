package ma.flashtix.inventory.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import ma.flashtix.inventory.domain.InventoryHold.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import ma.flashtix.inventory.domain.InventoryHold;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryService {
    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);
    private static final Duration TTL = Duration.ofMinutes(5);
    /** Filet de sécurité : le résultat du paiement ferme normalement le verrou bien avant. */
    private static final Duration PAYMENT_TTL = Duration.ofHours(24);
    private static final DefaultRedisScript<Long> HOLD = script("hold");
    private static final DefaultRedisScript<Long> RELEASE = script("release");

    private final EntityManager db;
    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public InventoryService(EntityManager db, JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.db = db;
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @Transactional
    public void hold(long bookingId, long eventId, int quantity, List<String> requested) {
        hold(bookingId, eventId, quantity, requested, null);
    }

    @Transactional
    public void hold(long bookingId, long eventId, int quantity, List<String> requested, String clientEmail) {
        hold(bookingId, eventId, quantity, requested, clientEmail, null);
    }

    @Transactional
    public void hold(long bookingId, long eventId, int quantity, List<String> requested, String clientEmail,
                     String category) {
        validateId(bookingId);
        validateId(eventId);
        if (clientEmail != null && clientEmail.length() > 254) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Adresse email trop longue");
        }
        if (quantity < 1 || quantity > 4 || (!requested.isEmpty() && requested.size() != quantity)
                || requested.stream().anyMatch(s -> s == null || s.isBlank() || s.length() > 255)
                || new HashSet<>(requested).size() != requested.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sélection de places invalide");
        }

        // Même ordre pour tous les appels : commande, puis événement. Les ventes
        // de deux événements différents ne se bloquent pas entre elles.
        lock(-bookingId);
        lock(eventId);
        Instant now = jdbc.queryForObject("select clock_timestamp()", Timestamp.class).toInstant();
        InventoryHold existing = db.find(InventoryHold.class, bookingId);
        if (existing != null) {
            if (existing.matches(eventId, quantity, requested, category) && existing.activeAt(now)) return;
            throw conflict();
        }

        if (requested.isEmpty() && category == null && jdbc.queryForList("""
                select distinct category_code from seats where event_id=? and category_code is not null limit 2
                """, String.class, eventId).size() > 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choisir une catégorie pour cette réservation");
        }

        // Une place peut apparaître plusieurs fois dans les anciennes données de test.
        // La regrouper par numéro empêche de la compter deux fois, même en admission générale.
        String query = """
                select s.seatNumber from Seat s where s.eventId = :event
                and not exists (select h.bookingId from InventoryHold h join h.seats n
                    where h.eventId = :event and h.released = false and h.expiresAt > :now
                    and n = s.seatNumber)
                """ + (category == null ? "" : " and s.categoryCode = :category ") + (requested.isEmpty() ? "" : " and s.seatNumber in :requested ") + """
                 group by s.seatNumber
                 having sum(case when s.status = 'DISPONIBLE' then 0 else 1 end) = 0
                 order by s.seatNumber
                """;
        var selection = db.createQuery(query, String.class)
                .setParameter("event", eventId).setParameter("now", now).setMaxResults(quantity);
        if (category != null) selection.setParameter("category", category);
        if (!requested.isEmpty()) selection.setParameter("requested", requested);
        List<String> seats = selection.getResultList();
        if (seats.size() != quantity) throw conflict();

        Instant expiresAt = now.plus(TTL);
        db.persist(new InventoryHold(bookingId, eventId, expiresAt, !requested.isEmpty(), seats, clientEmail, category));
        db.flush();
        Long result = redis.execute(HOLD, keys(eventId, seats), Long.toString(bookingId),
                Long.toString(expiresAt.toEpochMilli()));
        if (!Long.valueOf(1).equals(result)) throw conflict();
    }

    /**
     * Le paiement commence : les places restent bloquées jusqu'à son résultat, même s'il arrive après les
     * cinq minutes. 409 si le verrou est déjà fermé, sauf si les places sont déjà vendues à cette commande.
     */
    @Transactional
    public void keepForPayment(long bookingId) {
        validateId(bookingId);
        lock(-bookingId);
        InventoryHold hold = db.find(InventoryHold.class, bookingId, LockModeType.PESSIMISTIC_WRITE);
        if (hold == null) throw conflict();
        if (hold.sold()) return;
        lock(hold.eventId());
        Instant now = jdbc.queryForObject("select clock_timestamp()", Timestamp.class).toInstant();
        if (!hold.activeAt(now)) throw conflict();
        Instant deadline = now.plus(PAYMENT_TTL);
        hold.keepUntil(deadline);
        db.flush();
        Long result = redis.execute(HOLD, keys(hold.eventId(), hold.seats()), Long.toString(bookingId),
                Long.toString(deadline.toEpochMilli()));
        if (!Long.valueOf(1).equals(result)) throw conflict();
    }

    @Transactional
    public void release(long bookingId) {
        validateId(bookingId);
        finish(bookingId, null, null, Outcome.CANCELLED);
    }

    @Transactional
    public void paymentSucceeded(long bookingId, Long eventId, Long paymentId) {
        finish(bookingId, eventId, paymentId, Outcome.SOLD);
    }

    @Transactional
    public void paymentFailed(long bookingId, Long eventId) {
        finish(bookingId, eventId, null, Outcome.PAYMENT_FAILED);
    }

    private void finish(long bookingId, Long eventId, Long paymentId, Outcome requested) {
        lock(-bookingId);
        // Le planificateur peut expirer cette ligne sans avoir reçu de message Kafka.
        InventoryHold hold = db.find(InventoryHold.class, bookingId, LockModeType.PESSIMISTIC_WRITE);
        if (hold == null || (eventId != null && eventId.longValue() != hold.eventId())) {
            if (requested != Outcome.CANCELLED) {
                log.warn("Paiement sans verrou correspondant : commande {}, événement {}", bookingId, eventId);
            }
            return;
        }
        lock(hold.eventId());
        Instant now = jdbc.queryForObject("select clock_timestamp()", Timestamp.class).toInstant();
        if (!hold.activeAt(now)) {
            if (!hold.closed()) {
                hold.finish(Outcome.EXPIRED);
            }
            if (requested == Outcome.SOLD && !hold.sold()) {
                hold.recordLatePayment(paymentId);
                log.warn("Paiement {} à rapprocher pour la commande fermée {}", paymentId, bookingId);
            }
            return;
        }
        if (requested == Outcome.SOLD) {
            db.createQuery("""
                    update Seat s set s.status = 'VENDUE'
                    where s.eventId = :event and s.seatNumber in :seats
                    """).setParameter("event", hold.eventId()).setParameter("seats", hold.seats()).executeUpdate();
        }
        redis.execute(RELEASE, keys(hold.eventId(), hold.seats()), Long.toString(bookingId));
        hold.finish(requested);
    }

    private void lock(long key) {
        jdbc.query("select pg_advisory_xact_lock(?)", rs -> { }, key);
    }

    private static List<String> keys(long event, List<String> seats) {
        return seats.stream().map(s -> "inventory:{" + event + "}:seat:" + s).toList();
    }

    private static DefaultRedisScript<Long> script(String name) {
        var script = new DefaultRedisScript<Long>();
        script.setLocation(new ClassPathResource("scripts/" + name + ".lua"));
        script.setResultType(Long.class);
        return script;
    }

    private static void validateId(long id) {
        if (id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant invalide");
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Stock indisponible ou commande incompatible");
    }
}
