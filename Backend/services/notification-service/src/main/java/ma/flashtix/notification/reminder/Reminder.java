package ma.flashtix.notification.reminder;

import java.time.LocalDateTime;
import ma.flashtix.notification.messaging.event.PaymentSucceededEvent;

/** Rappel à envoyer avant l'événement, préparé à partir de {@code payment.succeeded}. */
public record Reminder(
        Long bookingId,
        String clientEmail,
        String clientName,
        String eventTitle,
        LocalDateTime eventDate,
        String venue) {

    static Reminder of(PaymentSucceededEvent e) {
        return new Reminder(e.bookingId(), e.clientEmail(), e.clientName(), e.eventTitle(), e.eventDate(), e.venue());
    }
}
