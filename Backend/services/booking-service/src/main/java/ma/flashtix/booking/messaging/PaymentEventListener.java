package ma.flashtix.booking.messaging;

import java.util.Optional;
import ma.flashtix.booking.config.KafkaTopics;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.domain.BookingStatus;
import ma.flashtix.booking.messaging.event.PaymentFailedEvent;
import ma.flashtix.booking.messaging.event.PaymentSucceededEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Idempotent : seule une commande PENDING change de statut, un message reçu deux fois est sans effet. */
@Component
public class PaymentEventListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventListener.class);

    private final BookingRepository bookings;

    public PaymentEventListener(BookingRepository bookings) {
        this.bookings = bookings;
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_SUCCEEDED)
    @Transactional
    public void onPaymentSucceeded(PaymentSucceededEvent event) {
        find(event.bookingId(), KafkaTopics.PAYMENT_SUCCEEDED).ifPresent(booking -> {
            if (!booking.confirm() && booking.getStatus() != BookingStatus.CONFIRMED) {
                // Les places sont déjà libérées : RefundService demande le remboursement à Payment
                booking.requestRefund();
                log.warn("Commande {} payée (paiement {}) alors qu'elle est {}",
                        booking.getId(), event.paymentId(), booking.getStatus());
            }
        });
    }

    /** Inventory écoute aussi ce topic et libère lui-même les places. */
    @KafkaListener(topics = KafkaTopics.PAYMENT_FAILED)
    @Transactional
    public void onPaymentFailed(PaymentFailedEvent event) {
        find(event.bookingId(), KafkaTopics.PAYMENT_FAILED).ifPresent(Booking::cancel);
    }

    /** Réessayer un message sans commande valide ne servirait à rien : il est ignoré. */
    private Optional<Booking> find(Long bookingId, String topic) {
        Optional<Booking> booking = bookingId == null ? Optional.empty() : bookings.lockById(bookingId);
        if (booking.isEmpty()) {
            log.warn("Message {} ignoré : commande {} inconnue", topic, bookingId);
        }
        return booking;
    }
}
