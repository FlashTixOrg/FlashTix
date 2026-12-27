package ma.flashtix.booking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import ma.flashtix.booking.client.CatalogClient;
import ma.flashtix.booking.client.InventoryGateway;
import ma.flashtix.booking.client.PaymentGateway;
import ma.flashtix.booking.client.PaymentGateway.PaymentRequest;
import ma.flashtix.booking.client.WaitingRoomGateway;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.domain.CancelledEventRepository;
import ma.flashtix.booking.service.BookingExpiryJob;
import ma.flashtix.booking.service.RefundService;
import ma.flashtix.booking.domain.BookingStatus;
import ma.flashtix.booking.domain.EventSnapshot;
import ma.flashtix.booking.domain.PaymentOutcome;
import ma.flashtix.booking.service.TicketLimitLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class BookingPaymentTest {

    private static final LocalDateTime EVENT_DATE = LocalDateTime.of(2030, 6, 1, 18, 0);

    @Autowired private MockMvc mvc;
    @Autowired private BookingRepository repository;
    @Autowired private CancelledEventRepository cancelledEvents;
    @Autowired private RefundService refunds;
    @Autowired private BookingExpiryJob expiry;
    @MockBean private CatalogClient catalog;
    @MockBean private WaitingRoomGateway waitingRoom;
    @MockBean private InventoryGateway inventory;
    @MockBean private PaymentGateway payment;
    @MockBean private TicketLimitLock limitLock;
    @MockBean private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        cancelledEvents.deleteAll();
        when(payment.pay(any())).thenReturn(PaymentOutcome.ACCEPTED);
        when(inventory.keepForPayment(any())).thenReturn(true);
    }

    private Booking saved(LocalDateTime createdAt) {
        return repository.save(new Booking("sara", "sara@test.com", "Sara",
                new EventSnapshot(7L, "Concert", EVENT_DATE, "Tanger", new BigDecimal("150.50"), "FOSSE", "Fosse"), 2,
                List.of("A12", "A13"), createdAt));
    }

    private ResultActions send(String sub, Long id, String action, String key) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/bookings/" + id + "/" + action)
                .with(jwt().jwt(j -> j.subject(sub)).authorities(new SimpleGrantedAuthority("ROLE_CLIENT")));
        return mvc.perform(key == null ? request : request.header("Idempotency-Key", key));
    }

    private List<PaymentRequest> sentToPayment(int calls) {
        ArgumentCaptor<PaymentRequest> captor = ArgumentCaptor.forClass(PaymentRequest.class);
        verify(payment, times(calls)).pay(captor.capture());
        return captor.getAllValues();
    }

    @Test
    void chargesTheBookingAmountAndLeavesTheStatusToKafka() throws Exception {
        Booking b = saved(LocalDateTime.now());
        send("sara", b.getId(), "pay", "k1").andExpect(status().isOk())
                .andExpect(jsonPath("$.payment").value("ACCEPTED"))
                .andExpect(jsonPath("$.amount").value(301.0));

        PaymentRequest sent = sentToPayment(1).get(0);
        assertThat(sent.idempotencyKey()).isEqualTo("k1");
        assertThat(sent.bookingId()).isEqualTo(b.getId());
        assertThat(sent.amount()).isEqualByComparingTo("301.00");
        assertThat(sent.eventDate()).isEqualTo(EVENT_DATE);
        assertThat(sent.eventCity()).isEqualTo("Tanger");
        assertThat(sent.seats()).containsExactly("A12", "A13");
        assertThat(sent.category()).isEqualTo("Fosse");
        assertThat(repository.findById(b.getId()).orElseThrow().getStatus()).isEqualTo(BookingStatus.PENDING);
    }

    @Test
    void repeatedClicksReturnTheFirstResultWithoutCallingPaymentAgain() throws Exception {
        when(payment.pay(any())).thenReturn(PaymentOutcome.REFUSED);
        Booking b = saved(LocalDateTime.now());
        for (String key : List.of("k1", "k1", "other-tab")) {
            send("sara", b.getId(), "pay", key).andExpect(status().isOk())
                    .andExpect(jsonPath("$.payment").value("REFUSED"));
        }
        sentToPayment(1);
    }

    @Test
    void retryAfterPaymentWasUnavailableReusesTheFirstKey() throws Exception {
        when(payment.pay(any())).thenThrow(new IllegalStateException("timeout")).thenReturn(PaymentOutcome.ACCEPTED);
        Booking b = saved(LocalDateTime.now());
        send("sara", b.getId(), "pay", "k1").andExpect(status().isServiceUnavailable());
        send("sara", b.getId(), "pay", "k2").andExpect(status().isOk());

        assertThat(sentToPayment(2)).extracting(PaymentRequest::idempotencyKey).containsExactly("k1", "k1");
    }

    @Test
    void simultaneousClicksWithDifferentKeysAllUseOneKey() throws Exception {
        when(payment.pay(any())).thenAnswer(call -> {
            Thread.sleep(100); // les clics se chevauchent pendant l'appel à Payment
            return PaymentOutcome.ACCEPTED;
        });
        Booking b = saved(LocalDateTime.now());
        var pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> clicks = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                String key = "tab-" + i;
                clicks.add(pool.submit(() -> {
                    go.await();
                    return send("sara", b.getId(), "pay", key).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            for (Future<Integer> click : clicks) {
                assertThat(click.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(repository.findById(b.getId()).orElseThrow().getPaymentOutcome()).isEqualTo(PaymentOutcome.ACCEPTED);
        ArgumentCaptor<PaymentRequest> captor = ArgumentCaptor.forClass(PaymentRequest.class);
        verify(payment, atLeastOnce()).pay(captor.capture());
        assertThat(captor.getAllValues()).extracting(PaymentRequest::idempotencyKey).containsOnly(
                captor.getAllValues().get(0).idempotencyKey());
    }

    @Test
    void refusesExpiredNearlyExpiredCancelledAndForeignBookings() throws Exception {
        send("sara", saved(LocalDateTime.now().minusMinutes(6)).getId(), "pay", "k1").andExpect(status().isConflict());
        send("sara", saved(LocalDateTime.now().minusSeconds(280)).getId(), "pay", "k2").andExpect(status().isConflict());
        Booking cancelled = saved(LocalDateTime.now());
        cancelled.cancel();
        repository.save(cancelled);
        send("sara", cancelled.getId(), "pay", "k3").andExpect(status().isConflict());
        send("ahmed", saved(LocalDateTime.now()).getId(), "pay", "k4").andExpect(status().isNotFound());
        verify(payment, never()).pay(any());
    }

    @Test
    void requiresAKeyThatWasNotUsedForAnotherBooking() throws Exception {
        Booking first = saved(LocalDateTime.now());
        Booking second = saved(LocalDateTime.now());
        send("sara", first.getId(), "pay", null).andExpect(status().isBadRequest());
        send("sara", first.getId(), "pay", " ").andExpect(status().isBadRequest());
        send("sara", first.getId(), "pay", "x".repeat(101)).andExpect(status().isBadRequest());

        send("sara", first.getId(), "pay", "k1").andExpect(status().isOk());
        send("sara", second.getId(), "pay", "k1").andExpect(status().isConflict());
        sentToPayment(1);
    }

    @Test
    void cannotCancelOncePaymentHasStarted() throws Exception {
        when(payment.pay(any())).thenThrow(new IllegalStateException("timeout"));
        Booking b = saved(LocalDateTime.now());
        send("sara", b.getId(), "pay", "k1").andExpect(status().isServiceUnavailable());
        send("sara", b.getId(), "cancel", null).andExpect(status().isConflict());
        verify(inventory, never()).release(any());
    }

    private Booking confirmed() {
        Booking b = saved(LocalDateTime.now());
        b.confirm();
        return repository.save(b);
    }

    private ResultActions one(Booking b) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/bookings/" + b.getId())
                .with(jwt().jwt(j -> j.subject("sara")).authorities(new SimpleGrantedAuthority("ROLE_CLIENT"))));
    }

    private ResultActions cancelEvent(String azp) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/internal/bookings/events/7/cancellation")
                .with(jwt().jwt(j -> j.subject("x").claim("azp", azp))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENT"))));
    }

    @Test
    void cancelledEventClosesPaidBookingsAsRefunded() throws Exception {
        Booking paid = confirmed();
        Booking pending = saved(LocalDateTime.now());
        one(paid).andExpect(jsonPath("$.ticketUsable").value(true));

        cancelEvent("flashtix-frontend").andExpect(status().isForbidden());
        one(paid).andExpect(jsonPath("$.status").value("CONFIRMED"));

        cancelEvent("catalog-service").andExpect(status().isNoContent());
        cancelEvent("catalog-service").andExpect(status().isNoContent());
        one(paid).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refund").value("DONE"))
                .andExpect(jsonPath("$.ticketUsable").value(false));
        one(pending).andExpect(jsonPath("$.status").value("PENDING"));

        // Confirmation Kafka arrivée après l'annulation : rattrapée par le job
        Booking late = confirmed();
        refunds.run();
        one(late).andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.refund").value("DONE"));
        verify(payment, org.mockito.Mockito.never()).refund(any()); // Payment les a déjà remboursées lui-même
    }

    @Test
    void neverChargesForSeatsThatAreNoLongerHeld() throws Exception {
        when(inventory.keepForPayment(any())).thenReturn(false);
        send("sara", saved(LocalDateTime.now()).getId(), "pay", "k1").andExpect(status().isConflict());
        verify(payment, never()).pay(any());
    }

    @Test
    void unansweredPaymentIsSettledInsteadOfExpired() throws Exception {
        Booking b = saved(LocalDateTime.now().minusMinutes(6));
        b.startPayment("k1");
        repository.save(b);
        when(payment.pay(any())).thenThrow(new IllegalStateException("Payment arrêté")).thenReturn(PaymentOutcome.ACCEPTED);

        expiry.settleUnansweredPayments();
        expiry.expireOverdueBookings();
        Booking waiting = repository.findById(b.getId()).orElseThrow();
        assertThat(waiting.getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(waiting.getPaymentOutcome()).isNull();

        expiry.settleUnansweredPayments();
        expiry.settleUnansweredPayments();
        assertThat(repository.findById(b.getId()).orElseThrow().getPaymentOutcome()).isEqualTo(PaymentOutcome.ACCEPTED);
        assertThat(sentToPayment(2)).allMatch(PaymentRequest::resultOnly)
                .extracting(PaymentRequest::idempotencyKey).containsOnly("k1");
    }
}
