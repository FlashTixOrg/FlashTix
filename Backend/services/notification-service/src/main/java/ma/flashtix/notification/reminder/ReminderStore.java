package ma.flashtix.notification.reminder;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Rappels en attente, dans Redis pour survivre à un redémarrage du service :
 * {@code notif:reminders:due} (ZSET, score = heure d'envoi) et
 * {@code notif:reminders:data} (HASH, bookingId -> rappel en JSON).
 */
@Component
public class ReminderStore {

    static final String DUE = "notif:reminders:due";
    static final String DATA = "notif:reminders:data";

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> CLAIM =
            RedisScript.of(new ClassPathResource("scripts/claim-reminders.lua"), List.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public ReminderStore(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    /** Sans effet sur l'heure d'envoi si la commande a déjà un rappel (message relivré). */
    public void save(Reminder reminder, Instant sendAt) {
        String id = reminder.bookingId().toString();
        // Les données d'abord : un rappel dû a toujours son contenu.
        redis.opsForHash().put(DATA, id, write(reminder));
        redis.opsForZSet().addIfAbsent(DUE, id, sendAt.toEpochMilli());
    }

    /**
     * Prend les rappels dus et les repousse de {@code lease} : une autre instance ne les prend pas,
     * et ils reviennent tout seuls si l'envoi échoue. Appeler {@link #remove} après l'envoi.
     */
    public List<Reminder> claimDue(Instant now, Duration lease, int limit) {
        List<?> claimed = redis.execute(CLAIM, List.of(DUE, DATA), Long.toString(now.toEpochMilli()),
                Long.toString(now.plus(lease).toEpochMilli()), Integer.toString(limit));
        return claimed.stream().map(value -> read((String) value)).toList();
    }

    public void remove(Long bookingId) {
        redis.opsForZSet().remove(DUE, bookingId.toString());
        redis.opsForHash().delete(DATA, bookingId.toString());
    }

    private String write(Reminder reminder) {
        try {
            return json.writeValueAsString(reminder);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Rappel illisible", e);
        }
    }

    private Reminder read(String value) {
        try {
            return json.readValue(value, Reminder.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Rappel illisible", e);
        }
    }
}
