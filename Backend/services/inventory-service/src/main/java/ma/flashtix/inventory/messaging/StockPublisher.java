package ma.flashtix.inventory.messaging;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StockPublisher {
    public static final String TOPIC = "inventory.availability.changed";
    public record Change(long eventId, long revision, boolean full) {}
    private final JdbcTemplate db;
    private final KafkaTemplate<String, Object> kafka;

    public StockPublisher(JdbcTemplate db, KafkaTemplate<String, Object> kafka) {
        this.db = db;
        this.kafka = kafka;
    }

    @Transactional
    public boolean publishNext() {
        var pending = db.query("""
                select event_id, revision, is_full from inventory_stock_transitions t
                where not published and not exists (
                  select 1 from inventory_stock_transitions older where older.event_id=t.event_id
                  and not older.published and older.revision<t.revision)
                order by revision limit 1 for update skip locked
                """, (rs, i) -> new Change(rs.getLong(1), rs.getLong(2), rs.getBoolean(3)));
        if (pending.isEmpty()) return false;
        Change change = pending.get(0);
        try {
            kafka.send(TOPIC, Long.toString(change.eventId()), change).get(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Envoi interrompu", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Notification de stock en attente", e);
        }
        db.update("update inventory_stock_transitions set published=true where revision=?", change.revision());
        return true;
    }
}
