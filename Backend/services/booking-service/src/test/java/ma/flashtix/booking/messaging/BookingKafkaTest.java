package ma.flashtix.booking.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import ma.flashtix.booking.client.InventoryGateway;
import ma.flashtix.booking.client.PaymentGateway;
import ma.flashtix.booking.client.WaitingRoomGateway;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.domain.BookingStatus;
import ma.flashtix.booking.domain.EventSnapshot;
import ma.flashtix.booking.domain.PaymentOutcome;
import ma.flashtix.booking.domain.RefundStatus;
import ma.flashtix.booking.messaging.event.HoldExpiredEvent;
import ma.flashtix.booking.service.BookingExpiryJob;
import ma.flashtix.booking.service.RefundService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.JacksonUtils;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "spring.kafka.listener.auto-startup=true")
@EmbeddedKafka(partitions = 1, topics = {"payment.succeeded", "payment.failed", "hold.expired"},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext
class BookingKafkaTest {

    @Autowired private BookingRepository repository;
    @Autowired private BookingExpiryJob job;
    @Autowired private RefundService refunds;
    @Autowired private TransactionTemplate transaction;
    @Autowired private EmbeddedKafkaBroker broker;
    @SpyBean private HoldExpiredPublisher publisher;
    @MockBean private WaitingRoomGateway waitingRoom;
    @MockBean private InventoryGateway inventory;
    @MockBean private PaymentGateway payment;
    @MockBean private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    private Booking saved(LocalDateTime createdAt) {
        return repository.save(new Booking("sara", "sara@test.com", "Sara",
                new EventSnapshot(7L, "Concert", null, "Tanger", BigDecimal.TEN), 2, List.of("A12", "A13"), createdAt));
    }

    private BookingStatus status(Booking b) {
        return repository.findById(b.getId()).orElseThrow().getStatus();
    }

    private RefundStatus refund(Booking b) {
        return repository.findById(b.getId()).orElseThrow().getRefund();
    }

    private void waitFor(Booking b, BookingStatus expected) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(status(b)).isEqualTo(expected));
    }

    /** JSON brut, comme celui d'un autre service. */
    private void send(String topic, String json) throws Exception {
        var factory = new DefaultKafkaProducerFactory<>(KafkaTestUtils.producerProps(broker),
                new StringSerializer(), new StringSerializer());
        try {
            new KafkaTemplate<>(factory).send(topic, json).get();
        } finally {
            factory.destroy();
        }
    }

    private static String message(Booking b) {
        return """
                {"bookingId":%d,"paymentId":1,"clientEmail":"sara@test.com","eventDate":"2030-06-01T18:00:00",
                 "amount":20,"currency":"MAD","champInconnu":"ignoré"}""".formatted(b.getId());
    }

    /** Lit les messages comme le JsonMessageConverter des autres services. */
    private List<HoldExpiredEvent> expiredMessages(Booking b) throws Exception {
        var props = KafkaTestUtils.consumerProps("test-" + System.nanoTime(), "false", broker);
        List<HoldExpiredEvent> found = new ArrayList<>();
        try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(props,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumer, "hold.expired");
            consumer.seekToBeginning(consumer.assignment());
            for (ConsumerRecord<String, String> r : KafkaTestUtils.getRecords(consumer, Duration.ofSeconds(3))) {
                if (r.key().equals(b.getId().toString())) {
                    found.add(JacksonUtils.enhancedObjectMapper().readValue(r.value(), HoldExpiredEvent.class));
                }
            }
        }
        return found;
    }

    @Test
    void successConfirmsAndLaterMessagesChangeNothing() throws Exception {
        Booking b = saved(LocalDateTime.now());
        send("payment.succeeded", message(b));
        waitFor(b, BookingStatus.CONFIRMED);

        Booking marker = saved(LocalDateTime.now());
        send("payment.succeeded", message(b));
        send("payment.failed", message(b));
        send("payment.failed", message(marker)); // lu après les précédents sur payment.failed
        waitFor(marker, BookingStatus.CANCELLED);
        assertThat(status(b)).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void latePaymentDoesNotReviveAnExpiredBookingAndBadMessagesDoNotBlock() throws Exception {
        Booking expired = saved(LocalDateTime.now().minusMinutes(6));
        expired.expire();
        expired = repository.save(expired);
        Booking next = saved(LocalDateTime.now());

        send("payment.succeeded", "pas du json");
        send("payment.succeeded", "{}");
        send("payment.succeeded", "{\"bookingId\":999999}");
        send("payment.succeeded", message(expired));
        send("payment.succeeded", message(next));

        waitFor(next, BookingStatus.CONFIRMED);
        assertThat(status(expired)).isEqualTo(BookingStatus.EXPIRED);

        // Payment en panne : la demande reste enregistrée, puis elle est refaite
        doThrow(new IllegalStateException("Payment arrêté")).doNothing().when(payment).refund(expired.getId());
        refunds.run();
        assertThat(refund(expired)).isEqualTo(RefundStatus.REQUESTED);
        refunds.run();
        refunds.run();
        assertThat(refund(expired)).isEqualTo(RefundStatus.DONE);
        verify(payment, times(2)).refund(expired.getId());

        // Message reçu une seconde fois : pas de nouveau remboursement
        Booking last = saved(LocalDateTime.now());
        send("payment.succeeded", message(expired));
        send("payment.succeeded", message(last));
        waitFor(last, BookingStatus.CONFIRMED);
        assertThat(refund(expired)).isEqualTo(RefundStatus.DONE);
        assertThat(refund(next)).isNull();
    }

    @Test
    void jobExpiresOnlyUnpaidOverdueBookingsAndPublishesOnce() throws Exception {
        Booking overdue = saved(LocalDateTime.now().minusMinutes(6));
        Booking fresh = saved(LocalDateTime.now());
        Booking paid = saved(LocalDateTime.now().minusMinutes(6));
        paid.startPayment("k-paid");
        repository.save(paid);
        transaction.executeWithoutResult(tx -> repository.recordPayment(paid.getId(), PaymentOutcome.ACCEPTED));

        job.expireOverdueBookings();
        job.expireOverdueBookings();

        assertThat(status(overdue)).isEqualTo(BookingStatus.EXPIRED);
        assertThat(status(fresh)).isEqualTo(BookingStatus.PENDING);
        assertThat(status(paid)).isEqualTo(BookingStatus.PENDING);

        List<HoldExpiredEvent> messages = expiredMessages(overdue);
        assertThat(messages).hasSize(1);
        HoldExpiredEvent m = messages.get(0);
        assertThat(m.clientEmail()).isEqualTo("sara@test.com");
        assertThat(m.eventTitle()).isEqualTo("Concert");
        assertThat(m.seats()).containsExactly("A12", "A13");
        assertThat(m.expiredAt()).isAfter(overdue.getExpiresAt());
        assertThat(expiredMessages(paid)).isEmpty();
    }

    @Test
    void bookingStaysPendingUntilKafkaAcceptsTheMessage() {
        Booking overdue = saved(LocalDateTime.now().minusMinutes(6));
        doThrow(new KafkaException("Kafka arrêté")).when(publisher).publish(any(), any());
        job.expireOverdueBookings();
        assertThat(status(overdue)).isEqualTo(BookingStatus.PENDING);

        doCallRealMethod().when(publisher).publish(any(), any());
        job.expireOverdueBookings();
        assertThat(status(overdue)).isEqualTo(BookingStatus.EXPIRED);
    }
}
