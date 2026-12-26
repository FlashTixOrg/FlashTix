package ma.flashtix.inventory.messaging;

import jakarta.persistence.EntityManager;
import ma.flashtix.inventory.service.AvailabilityService;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import ma.flashtix.inventory.config.KafkaTopics;
import ma.flashtix.inventory.domain.InventoryHold;
import ma.flashtix.inventory.messaging.event.HoldExpiredEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExpirationPublisher {
    private final JdbcTemplate jdbc;
    private final EntityManager db;
    private final KafkaTemplate<String, Object> kafka;

    private final AvailabilityService availability;

    public ExpirationPublisher(JdbcTemplate jdbc, EntityManager db, KafkaTemplate<String, Object> kafka, AvailabilityService availability) {
        this.availability = availability;
        this.jdbc = jdbc;
        this.db = db;
        this.kafka = kafka;
    }

    @Transactional
    public void expireDue() {
        var affected = jdbc.queryForList("""
                update inventory_holds set released = true, outcome = 'EXPIRED'
                where booking_id in (select booking_id from inventory_holds
                    where released = false and expires_at <= statement_timestamp()
                    order by expires_at limit 500 for update skip locked)
                returning event_id
                """, Long.class);
        for (long id : affected.stream().distinct().sorted().toList()) {
            jdbc.query("select pg_advisory_xact_lock(?)", rs -> { }, id);
            availability.refresh(id);
        }
    }

    // La ligne expirée sert de boîte d’envoi durable jusqu’à l’acquittement Kafka.
    @Transactional
    public boolean publishNext() {
        var ids = jdbc.queryForList("""
                select booking_id from inventory_holds where outcome = 'EXPIRED'
                and expiry_published_at is null order by expires_at, booking_id
                limit 1 for update skip locked
                """, Long.class);
        if (ids.isEmpty()) return false;
        InventoryHold hold = db.find(InventoryHold.class, ids.get(0));
        var event = new HoldExpiredEvent(hold.bookingId(), null, hold.clientEmail(), null,
                hold.eventId(), null, hold.seats(), LocalDateTime.ofInstant(hold.expiresAt(), ZoneOffset.UTC));
        try {
            kafka.send(KafkaTopics.HOLD_EXPIRED, Long.toString(hold.bookingId()), event)
                    .get(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Publication interrompue", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Événement d’expiration en attente de publication", e);
        }
        hold.markPublished(Instant.now());
        return true;
    }
}
