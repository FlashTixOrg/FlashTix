package ma.flashtix.notification.messaging.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Message du topic {@code payment.succeeded}.
 * Champs indispensables pour Notification : {@code bookingId}, {@code clientEmail}.
 * Si {@code tickets} est vide, {@code quantity} billets (1 par défaut) sont générés.
 */
public record PaymentSucceededEvent(
        Long bookingId,
        Long paymentId,
        String clientId,
        String clientEmail,
        String clientName,
        Long eventId,
        String eventTitle,
        LocalDateTime eventDate,
        String venue,
        BigDecimal amount,
        String currency,
        Integer quantity,
        List<TicketInfo> tickets) {
}
