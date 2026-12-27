package ma.flashtix.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;
import ma.flashtix.payment.domain.CancelledEvent;
import ma.flashtix.payment.domain.CancelledEventRepository;
import ma.flashtix.payment.domain.Payment;
import ma.flashtix.payment.domain.PaymentRepository;
import ma.flashtix.payment.messaging.event.PaymentFailedEvent;
import ma.flashtix.payment.messaging.event.PaymentSucceededEvent;
import ma.flashtix.payment.messaging.event.TicketInfo;
import ma.flashtix.payment.web.dto.PaymentRequest;
import ma.flashtix.payment.web.dto.PaymentResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentService {

    private static final String CURRENCY = "MAD";

    private final PaymentRepository payments;
    private final CancelledEventRepository cancelledEvents;
    private final SimulatedBank bank;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;

    public PaymentService(PaymentRepository payments, CancelledEventRepository cancelledEvents, SimulatedBank bank,
                          TransactionTemplate transaction, ObjectMapper json) {
        this.payments = payments;
        this.cancelledEvents = cancelledEvents;
        this.bank = bank;
        this.transaction = transaction;
        this.json = json;
    }

    /** Une clé déjà connue renvoie le premier résultat, sans nouveau débit, même si les appels sont simultanés. */
    public PaymentResponse pay(PaymentRequest request) {
        return payments.findByIdempotencyKey(request.idempotencyKey())
                .map(known -> replay(known, request))
                .orElseGet(() -> payOnce(request));
    }

    private PaymentResponse payOnce(PaymentRequest request) {
        try {
            return transaction.execute(tx -> {
                LocalDateTime now = LocalDateTime.now();
                Payment payment = new Payment(request.idempotencyKey(), request.bookingId(), request.eventId(),
                        request.amount(), now);
                // La clé est écrite AVANT le débit : un second appel simultané attend ici, puis échoue
                payments.saveAndFlush(payment);
                payment.settle(refusal(request));
                payment.prepareMessage(message(payment, request));
                return PaymentResponse.of(payment);
            });
        } catch (DataIntegrityViolationException e) {
            return payments.findByIdempotencyKey(request.idempotencyKey())
                    .map(known -> replay(known, request))
                    .orElseThrow(() -> e);
        }
    }

    /** @return motif du refus, null si le client est débité */
    private String refusal(PaymentRequest request) {
        if (request.resultOnly()) {
            return "Délai de paiement dépassé";
        }
        return cancelledEvents.existsById(request.eventId()) ? "Événement annulé" : bank.charge();
    }

    private static PaymentResponse replay(Payment known, PaymentRequest request) {
        if (!known.getBookingId().equals(request.bookingId()) || known.getAmount().compareTo(request.amount()) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Clé d'idempotence déjà utilisée pour un autre paiement");
        }
        return PaymentResponse.of(known);
    }

    /** Remboursement simulé d'une commande. Le répéter est sans effet. */
    @Transactional
    public PaymentResponse refund(Long bookingId) {
        return payments.lockAcceptedByBookingId(bookingId).stream()
                .peek(payment -> payment.refund(LocalDateTime.now()))
                .reduce((first, last) -> last)
                .map(PaymentResponse::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Aucun paiement accepté pour cette commande"));
    }

    /** Rembourse tous les paiements d'un événement annulé et refuse les suivants. Le répéter est sans effet. */
    public void cancelEvent(Long eventId) {
        try {
            transaction.executeWithoutResult(tx -> {
                if (!cancelledEvents.existsById(eventId)) {
                    cancelledEvents.saveAndFlush(new CancelledEvent(eventId, LocalDateTime.now()));
                }
            });
        } catch (DataIntegrityViolationException e) {
            // Annulation simultanée : l'événement est déjà marqué
        }
        refundCancelledEvents();
    }

    /** Relancé par PaymentJobs : rattrape un paiement accepté pendant que l'événement était annulé. */
    public int refundCancelledEvents() {
        return transaction.execute(tx -> payments.refundCancelledEvents(LocalDateTime.now()));
    }

    private String message(Payment payment, PaymentRequest r) {
        Object event = payment.isAccepted()
                ? new PaymentSucceededEvent(r.bookingId(), payment.getId(), r.clientId(), r.clientEmail(),
                        r.clientName(), r.eventId(), r.eventTitle(), r.eventDate(), r.eventCity(), r.amount(),
                        CURRENCY, r.quantity(), tickets(r))
                : new PaymentFailedEvent(r.bookingId(), r.clientId(), r.clientEmail(), r.clientName(), r.eventId(),
                        r.eventTitle(), r.amount(), CURRENCY, payment.getFailureReason(), false);
        try {
            return json.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Message Kafka impossible à écrire", e);
        }
    }

    /** Un billet par place, numéroté bookingId-1, bookingId-2... comme le fait Notification. */
    private static List<TicketInfo> tickets(PaymentRequest r) {
        List<String> seats = r.seats() == null ? List.of() : r.seats();
        BigDecimal price = r.amount().divide(BigDecimal.valueOf(r.quantity()), 2, RoundingMode.HALF_UP);
        return IntStream.range(0, r.quantity())
                .mapToObj(i -> new TicketInfo(r.bookingId() + "-" + (i + 1),
                        i < seats.size() ? seats.get(i) : null, r.category(), price))
                .toList();
    }
}
