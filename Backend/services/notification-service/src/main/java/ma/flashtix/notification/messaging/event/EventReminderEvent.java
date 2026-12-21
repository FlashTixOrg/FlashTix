package ma.flashtix.notification.messaging.event;

import java.time.LocalDateTime;

/**
 * Message du topic {@code event.reminder}, publié par le planificateur de Booking
 * (par exemple 24 h avant l'événement), une fois par commande confirmée.
 * Indispensables : {@code bookingId}, {@code clientEmail}.
 */
public record EventReminderEvent(
        Long bookingId,
        String clientId,
        String clientEmail,
        String clientName,
        Long eventId,
        String eventTitle,
        LocalDateTime eventDate,
        String venue) {
}
