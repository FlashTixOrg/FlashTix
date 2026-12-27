package ma.flashtix.notification.messaging.event;

import java.math.BigDecimal;

/**
 * Message du topic {@code payment.failed}. Indispensables : {@code bookingId}, {@code clientEmail}.
 *
 * @param refunded true si le paiement avait réussi puis a été remboursé ; false si le champ est absent
 */
public record PaymentFailedEvent(
        Long bookingId,
        String clientId,
        String clientEmail,
        String clientName,
        Long eventId,
        String eventTitle,
        BigDecimal amount,
        String currency,
        String reason,
        boolean refunded) {
}
