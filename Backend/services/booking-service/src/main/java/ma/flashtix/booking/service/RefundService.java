package ma.flashtix.booking.service;

import ma.flashtix.booking.client.PaymentGateway;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.domain.CancelledEvent;
import ma.flashtix.booking.domain.CancelledEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Événements annulés et paiements arrivés trop tard. */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private static final Limit BATCH = Limit.of(100);

    private final BookingRepository bookings;
    private final CancelledEventRepository cancelledEvents;
    private final PaymentGateway payment;
    private final TransactionTemplate transaction;

    public RefundService(BookingRepository bookings, CancelledEventRepository cancelledEvents, PaymentGateway payment,
                         TransactionTemplate transaction) {
        this.bookings = bookings;
        this.cancelledEvents = cancelledEvents;
        this.payment = payment;
        this.transaction = transaction;
    }

    /**
     * Catalog appelle Payment avant Booking : les clients sont déjà remboursés, il reste à fermer leurs
     * commandes. Le répéter est sans effet.
     */
    public void cancelEvent(Long eventId) {
        transaction.executeWithoutResult(tx -> cancelledEvents.save(new CancelledEvent(eventId)));
        closeBookingsOfCancelledEvents();
    }

    @Scheduled(initialDelayString = "${booking.refund-interval:PT15S}",
               fixedDelayString = "${booking.refund-interval:PT15S}")
    public void run() {
        closeBookingsOfCancelledEvents(); // commandes confirmées après l'annulation
        refundLatePayments();
    }

    private void closeBookingsOfCancelledEvents() {
        transaction.executeWithoutResult(tx -> bookings.closeConfirmedOfCancelledEvents());
    }

    /** Payment accepte d'être appelé plusieurs fois : en cas d'échec, la demande est refaite au passage suivant. */
    private void refundLatePayments() {
        for (Long id : bookings.findIdsToRefund(BATCH)) {
            try {
                payment.refund(id);
                transaction.executeWithoutResult(tx -> bookings.markRefunded(id));
                log.info("Commande {} remboursée : payée après sa fermeture", id);
            } catch (RuntimeException e) {
                log.warn("Commande {} non remboursée, nouvel essai au prochain passage : {}", id, e.getMessage());
            }
        }
    }
}
