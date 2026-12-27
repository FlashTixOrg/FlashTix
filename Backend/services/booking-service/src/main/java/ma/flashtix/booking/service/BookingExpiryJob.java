package ma.flashtix.booking.service;

import java.time.LocalDateTime;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.messaging.HoldExpiredPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Expire les commandes non payées à temps et prévient Inventory et Notification. */
@Component
public class BookingExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryJob.class);
    private static final Limit BATCH = Limit.of(100);

    private final BookingRepository bookings;
    private final BookingService service;
    private final HoldExpiredPublisher publisher;
    private final TransactionTemplate transaction;

    public BookingExpiryJob(BookingRepository bookings, BookingService service, HoldExpiredPublisher publisher,
                            TransactionTemplate transaction) {
        this.bookings = bookings;
        this.service = service;
        this.publisher = publisher;
        this.transaction = transaction;
    }

    @Scheduled(initialDelayString = "${booking.expiry-interval:PT15S}",
               fixedDelayString = "${booking.expiry-interval:PT15S}")
    public void expireOverdueBookings() {
        for (Long id : bookings.findOverdueIds(LocalDateTime.now(), BATCH)) {
            try {
                transaction.executeWithoutResult(tx -> expire(id));
            } catch (RuntimeException e) {
                log.warn("Commande {} non expirée, nouvel essai au prochain passage", id, e);
            }
        }
    }

    /** Le message Kafka de Payment confirme ou annule ensuite la commande. */
    @Scheduled(initialDelayString = "${booking.expiry-interval:PT15S}",
               fixedDelayString = "${booking.expiry-interval:PT15S}")
    public void settleUnansweredPayments() {
        for (Long id : bookings.findUnansweredIds(LocalDateTime.now(), BATCH)) {
            try {
                service.settleUnansweredPayment(id);
            } catch (RuntimeException e) {
                log.warn("Paiement de la commande {} toujours sans réponse, nouvel essai au prochain passage : {}",
                        id, e.getMessage());
            }
        }
    }

    /**
     * Le message part avant le commit : si Kafka ne répond pas, tout est annulé et réessayé.
     * Au pire le message est envoyé deux fois, jamais perdu.
     */
    private void expire(Long id) {
        LocalDateTime now = LocalDateTime.now();
        bookings.lockById(id).filter(b -> b.isOverdue(now)).ifPresent(b -> {
            b.expire();
            publisher.publish(b, now);
        });
    }
}
