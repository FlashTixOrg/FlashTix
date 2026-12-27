package ma.flashtix.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import ma.flashtix.payment.domain.CancelledEventRepository;
import ma.flashtix.payment.domain.Payment;
import ma.flashtix.payment.domain.PaymentRepository;
import ma.flashtix.payment.domain.PaymentStatus;
import ma.flashtix.payment.messaging.PaymentPublisher;
import ma.flashtix.payment.messaging.event.PaymentFailedEvent;
import ma.flashtix.payment.messaging.event.PaymentSucceededEvent;
import ma.flashtix.payment.service.SimulatedBank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentTest {

    @Autowired MockMvc api;
    @Autowired PaymentRepository payments;
    @Autowired CancelledEventRepository cancelledEvents;
    @Autowired PaymentPublisher publisher;
    @SpyBean SimulatedBank bank;
    @MockBean KafkaTemplate<String, Object> kafka;

    @BeforeEach
    void setUp() {
        payments.deleteAllInBatch();
        cancelledEvents.deleteAll();
        doReturn(CompletableFuture.completedFuture(null)).when(kafka).send(anyString(), anyString(), any());
    }

    @Test
    void acceptedPaymentIsPublishedOnceWithItsTickets() throws Exception {
        pay("k1", 101, 7).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ACCEPTED"));

        assertThat(publisher.publishNext()).isTrue();
        assertThat(publisher.publishNext()).isFalse();
        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(kafka, times(1)).send(eq("payment.succeeded"), eq("101"), sent.capture());
        PaymentSucceededEvent event = (PaymentSucceededEvent) sent.getValue();
        assertThat(event.paymentId()).isEqualTo(only().getId());
        assertThat(event.clientEmail()).isEqualTo("sara@example.com");
        assertThat(event.venue()).isEqualTo("Tanger");
        assertThat(event.eventDate()).isEqualTo("2030-06-20T20:00:00");
        assertThat(event.tickets()).extracting(t -> t.ticketId() + "/" + t.seat() + "/" + t.price())
                .containsExactly("101-1/A12/300.00", "101-2/A13/300.00");
    }

    @Test
    void refusedPaymentPublishesTheReason() throws Exception {
        doReturn("Carte refusée").when(bank).charge();
        pay("k1", 101, 7).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("REFUSED"))
                .andExpect(jsonPath("$.reason").value("Carte refusée"));

        publisher.publishNext();
        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(kafka).send(eq("payment.failed"), eq("101"), sent.capture());
        assertThat(((PaymentFailedEvent) sent.getValue()).reason()).isEqualTo("Carte refusée");
        assertThat(((PaymentFailedEvent) sent.getValue()).refunded()).isFalse();
    }

    @Test
    void sameKeyReturnsFirstResultWithoutNewCharge() throws Exception {
        doReturn("Carte refusée").doReturn(null).when(bank).charge();
        pay("k1", 101, 7).andExpect(jsonPath("$.outcome").value("REFUSED"));
        pay("k1", 101, 7).andExpect(jsonPath("$.outcome").value("REFUSED"));
        verify(bank, times(1)).charge();
        pay("k1", 102, 7).andExpect(status().isConflict());
        assertThat(payments.count()).isOne();
    }

    @Test
    void simultaneousCallsChargeOnce() throws Exception {
        int calls = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(calls);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < calls; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return pay("k1", 101, 7).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                }));
            }
            start.countDown();
            String first = results.get(0).get();
            for (Future<String> result : results) {
                assertThat(result.get()).isEqualTo(first);
            }
        } finally {
            pool.shutdownNow();
        }
        verify(bank, times(1)).charge();
        assertThat(payments.count()).isOne();
    }

    @Test
    void resultWaitsInDatabaseWhileKafkaIsDown() throws Exception {
        pay("k1", 101, 7);
        doReturn(CompletableFuture.failedFuture(new IllegalStateException("Kafka arrêté")))
                .when(kafka).send(anyString(), anyString(), any());
        assertThatThrownBy(publisher::publishNext).isInstanceOf(KafkaException.class);
        assertThat(only().getPublishedAt()).isNull();

        doReturn(CompletableFuture.completedFuture(null)).when(kafka).send(anyString(), anyString(), any());
        assertThat(publisher.publishNext()).isTrue();
        assertThat(only().getPublishedAt()).isNotNull();
    }

    @Test
    void refundIsIdempotentAndNeedsAnAcceptedPayment() throws Exception {
        pay("k1", 101, 7);
        for (int i = 0; i < 2; i++) {
            api.perform(put("/internal/payments/bookings/101/refund").with(service("booking-service")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        }
        pay("k1", 101, 7).andExpect(jsonPath("$.outcome").value("ACCEPTED"));

        doReturn("Carte refusée").when(bank).charge();
        pay("k2", 102, 7);
        api.perform(put("/internal/payments/bookings/102/refund").with(service("booking-service")))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelledEventRefundsItsPaymentsAndRefusesNewOnes() throws Exception {
        pay("k1", 101, 7);
        pay("k2", 102, 8);
        for (int i = 0; i < 2; i++) {
            api.perform(put("/internal/payments/events/7/cancellation").with(service("catalog-service")))
                    .andExpect(status().isNoContent());
        }
        assertThat(payments.findByIdempotencyKey("k1").orElseThrow().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(payments.findByIdempotencyKey("k2").orElseThrow().getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        pay("k3", 103, 7).andExpect(jsonPath("$.reason").value("Événement annulé"));
        verify(bank, times(2)).charge();
    }

    private ResultActions resultOnly(String key, long bookingId) throws Exception {
        return api.perform(post("/internal/payments").with(service("booking-service")).contentType("application/json")
                .content(body(key, bookingId, 7).replace("\"amount\":600", "\"amount\":600,\"resultOnly\":true")));
    }

    @Test
    void afterTheDeadlineTheResultIsReturnedButNothingIsCharged() throws Exception {
        pay("k1", 101, 7);
        resultOnly("k1", 101).andExpect(jsonPath("$.outcome").value("ACCEPTED"));

        resultOnly("k2", 102).andExpect(jsonPath("$.outcome").value("REFUSED"))
                .andExpect(jsonPath("$.reason").value("Délai de paiement dépassé"));
        // L'appel d'origine, resté bloqué sur le réseau, arrive après coup
        pay("k2", 102, 7).andExpect(jsonPath("$.outcome").value("REFUSED"));
        verify(bank, times(1)).charge();
    }

    @Test
    void clientIsToldOnceAboutARefund() throws Exception {
        pay("k1", 101, 7);
        pay("k2", 102, 8);
        while (publisher.publishNext()) { }
        api.perform(put("/internal/payments/events/7/cancellation").with(service("catalog-service")));
        api.perform(put("/internal/payments/bookings/102/refund").with(service("booking-service")));
        while (publisher.publishNext()) { }

        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(kafka, times(2)).send(eq("payment.failed"), anyString(), sent.capture());
        assertThat(sent.getAllValues()).map(e -> (PaymentFailedEvent) e).allMatch(PaymentFailedEvent::refunded)
                .extracting(e -> e.bookingId() + " " + e.clientEmail() + " " + e.amount() + " " + e.reason())
                .containsExactly("101 sara@example.com 600 Événement annulé",
                        "102 sara@example.com 600 Paiement reçu après la fermeture de la commande");
    }

    @Test
    void onlyTheRightServiceMayCall() throws Exception {
        api.perform(post("/internal/payments").contentType("application/json").content(body("k1", 101, 7)))
                .andExpect(status().isUnauthorized());
        for (String caller : List.of("flashtix-frontend", "catalog-service")) {
            api.perform(post("/internal/payments").with(service(caller))
                    .contentType("application/json").content(body("k1", 101, 7))).andExpect(status().isForbidden());
        }
        api.perform(put("/internal/payments/events/7/cancellation").with(service("booking-service")))
                .andExpect(status().isForbidden());
        verify(bank, never()).charge();
    }

    @Test
    void incompleteRequestIsRejected() throws Exception {
        api.perform(post("/internal/payments").with(service("booking-service")).contentType("application/json")
                .content("{\"idempotencyKey\":\"k1\",\"bookingId\":101}")).andExpect(status().isBadRequest());
        assertThat(payments.count()).isZero();
    }

    @Test
    void failureRateDecidesTheResult() {
        assertThat(new SimulatedBank(0).charge()).isNull();
        assertThat(new SimulatedBank(1).charge()).isNotBlank();
        assertThatThrownBy(() -> new SimulatedBank(1.5)).isInstanceOf(IllegalArgumentException.class);
    }

    private Payment only() {
        assertThat(payments.count()).isOne();
        return payments.findAll().get(0);
    }

    private ResultActions pay(String key, long bookingId, long eventId) throws Exception {
        return api.perform(post("/internal/payments").with(service("booking-service"))
                .contentType("application/json").content(body(key, bookingId, eventId)));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor service(String clientId) {
        return jwt().jwt(j -> j.claim("azp", clientId));
    }

    private static String body(String key, long bookingId, long eventId) {
        return """
                {"idempotencyKey":"%s","bookingId":%d,"clientId":"c1","clientEmail":"sara@example.com",
                 "clientName":"Sara","eventId":%d,"eventTitle":"Concert","eventDate":"2030-06-20T20:00:00",
                 "eventCity":"Tanger","quantity":2,"seats":["A12","A13"],"amount":600}
                """.formatted(key, bookingId, eventId);
    }
}
