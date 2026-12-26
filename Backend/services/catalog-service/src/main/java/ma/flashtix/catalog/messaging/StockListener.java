package ma.flashtix.catalog.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.stereotype.Component;
import org.springframework.util.backoff.FixedBackOff;

@Component
public class StockListener {
    public record Change(Long eventId, Long revision, Boolean full) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;

    public StockListener(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Bean
    DefaultErrorHandler catalogKafkaErrors() {
        var handler = new DefaultErrorHandler();
        handler.setBackOffFunction((record, error) -> {
            for (Throwable cause = error; cause != null; cause = cause.getCause()) {
                if (cause instanceof DataAccessException) return new FixedBackOff(1000, FixedBackOff.UNLIMITED_ATTEMPTS);
            }
            return null;
        });
        return handler;
    }

    @KafkaListener(topics = "inventory.availability.changed", groupId = "catalog-service")
    public void receive(String value) throws JsonProcessingException {
        Change change = json.readValue(value, Change.class);
        if (change.eventId() == null || change.revision() == null || change.full() == null
                || change.eventId() < 1 || change.revision() < 1) {
            throw new IllegalArgumentException("Notification de stock invalide");
        }
        db.update("""
                insert into catalog_stock_state(event_id,revision,is_full) values (?,?,?)
                on conflict(event_id) do update set revision=excluded.revision, is_full=excluded.is_full
                where catalog_stock_state.revision < excluded.revision
                """, change.eventId(), change.revision(), change.full());
    }
}
