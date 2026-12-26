package ma.flashtix.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.persistence.EntityManager;
import java.util.concurrent.CompletableFuture;
import org.springframework.kafka.support.SendResult;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import ma.flashtix.inventory.config.KafkaTopics;
import ma.flashtix.inventory.messaging.ExpirationPublisher;
import ma.flashtix.inventory.messaging.event.PaymentFailedEvent;
import ma.flashtix.inventory.messaging.event.PaymentSucceededEvent;
import ma.flashtix.inventory.service.InventoryService;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false", "eureka.client.enabled=false", "inventory.expiration.enabled=false",
        "spring.datasource.url=${INVENTORY_TEST_JDBC_URL}", "spring.jpa.hibernate.ddl-auto=update",
        "spring.kafka.bootstrap-servers=${INVENTORY_TEST_KAFKA}", "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer",
        "spring.kafka.producer.properties.spring.json.add.type.headers=false"
})
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_JDBC_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_KAFKA", matches = ".+")
class InventoryKafkaTest {
    @Autowired ma.flashtix.inventory.service.AvailabilityService availability;
    @Autowired ma.flashtix.inventory.messaging.StockPublisher stocks;
    @Autowired InventoryService inventory;
    @Autowired ExpirationPublisher expirations;
    @Autowired KafkaTemplate<String, Object> kafka;
    @Autowired TransactionTemplate transaction;
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate db;
    @Autowired StringRedisTemplate redis;
    @Autowired ObjectMapper json;
    private final long booking = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE / 4);
    private final long event = booking + 1;
    private static final String EMAIL = "client@example.org";

    @BeforeEach
    void hold() {
        db.update("insert into seats(event_id, seat_number, status) values (?, 'A12', 'DISPONIBLE')", event);
        inventory.hold(booking, event, 1, List.of("A12"), EMAIL);
    }

    @Test
    void lastHoldExpiresAndReopensStockOnce() {
        assertThat(availability.read(event).available()).isZero();
        db.update("update inventory_holds set expires_at=now()-interval '1 second' where booking_id=?", booking);
        assertThat(availability.read(event).available()).isOne();
        expirations.expireDue();
        expirations.expireDue();
        assertThat(db.queryForList("select is_full from inventory_stock_transitions where event_id=? order by revision",
                Boolean.class, event)).containsExactly(false, true, false);
        while (stocks.publishNext()) { /* acquitter les transitions via le broker de test */ }
        assertThat(db.queryForObject("select count(*) from inventory_stock_transitions where event_id=? and not published",
                Integer.class, event)).isZero();
    }

    @Test
    void successfulPaymentSellsOnceAndLateFailureCannotUndoIt() throws Exception {
        var paid = new PaymentSucceededEvent(booking, 123L, null, EMAIL, null, event, null, null, null,
                null, null, 1, List.of());
        kafka.send(KafkaTopics.PAYMENT_SUCCEEDED, Long.toString(booking), paid).get(15, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(outcome()).isEqualTo("SOLD"));
        inventory.paymentSucceeded(booking, event, 123L);
        inventory.paymentFailed(booking, event);
        inventory.release(booking);
        assertThat(seatStatus()).isEqualTo("VENDUE");
        assertThat(outcome()).isEqualTo("SOLD");
        assertThat(db.queryForList("select is_full from inventory_stock_transitions where event_id=? order by revision",
                Boolean.class, event)).containsExactly(false, true);
        assertThat(redis.hasKey(seatKey())).isFalse();
    }

    @Test
    void paymentFailureReleasesAndLateSuccessPreservesNewOwner() throws Exception {
        var failed = new PaymentFailedEvent(booking, null, EMAIL, null, event, null, null, null, "refus");
        kafka.send(KafkaTopics.PAYMENT_FAILED, Long.toString(booking), failed).get(15, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(outcome()).isEqualTo("PAYMENT_FAILED"));
        inventory.hold(booking + 2, event, 1, List.of("A12"), EMAIL);
        inventory.paymentSucceeded(booking, event, 321L);
        assertThat(db.queryForObject("select late_payment_id from inventory_holds where booking_id=?",
                Long.class, booking)).isEqualTo(321L);
        assertThat(redis.opsForValue().get(seatKey())).isEqualTo(Long.toString(booking + 2));
        assertThat(seatStatus()).isEqualTo("DISPONIBLE");
    }

    @Test
    void dueHoldProducesAnExpirationWithNotificationDetails() throws Exception {
        db.update("update inventory_holds set expires_at=now()-interval '1 second' where booking_id=?", booking);
        redis.delete(seatKey());
        inventory.hold(booking + 2, event, 1, List.of("A12"), EMAIL);
        expirations.expireDue();
        assertThat(outcome()).isEqualTo("EXPIRED");
        assertThat(redis.opsForValue().get(seatKey())).isEqualTo(Long.toString(booking + 2));
        while (expirations.publishNext()) { /* vider les expirations de la base de test */ }
        assertThat(expirations.publishNext()).isFalse();
        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                "bootstrap.servers", System.getenv("INVENTORY_TEST_KAFKA"),
                "group.id", "inventory-test-" + UUID.randomUUID(), "auto.offset.reset", "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(KafkaTopics.HOLD_EXPIRED));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (System.nanoTime() < deadline) {
                for (var message : consumer.poll(Duration.ofMillis(500))) {
                    if (Long.toString(booking).equals(message.key())) {
                        var payload = json.readTree(message.value());
                        assertThat(payload.get("bookingId").asLong()).isEqualTo(booking);
                        assertThat(payload.get("eventId").asLong()).isEqualTo(event);
                        assertThat(payload.get("clientEmail").asText()).isEqualTo(EMAIL);
                        assertThat(payload.get("seats").get(0).asText()).isEqualTo("A12");
                        return;
                    }
                }
            }
            throw new AssertionError("Événement hold.expired introuvable");
        }
    }

    @Test
    void unacknowledgedExpirationRemainsPendingForRetry() {
        db.update("update inventory_holds set expires_at=now()-interval '1 second' where booking_id=?", booking);
        expirations.expireDue();
        KafkaTemplate<String, Object> offline = new KafkaTemplate<>(kafka.getProducerFactory()) {
            @Override
            public CompletableFuture<SendResult<String, Object>> send(String topic, String key, Object value) {
                return CompletableFuture.failedFuture(new IllegalStateException("Kafka indisponible"));
            }
        };
        var unavailablePublisher = new ExpirationPublisher(db, entities, offline, availability);
        assertThatThrownBy(() -> transaction.execute(status -> unavailablePublisher.publishNext()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(published()).isFalse();
        while (expirations.publishNext()) { /* reprendre la publication */ }
        assertThat(published()).isTrue();
    }

    private boolean published() {
        return db.queryForObject("select expiry_published_at is not null from inventory_holds where booking_id=?",
                Boolean.class, booking);
    }

    private String seatKey() { return "inventory:{" + event + "}:seat:A12"; }

    private String seatStatus() {
        return db.queryForObject("select status from seats where event_id=?", String.class, event);
    }

    private String outcome() {
        return db.queryForObject("select outcome from inventory_holds where booking_id=?", String.class, booking);
    }
}
