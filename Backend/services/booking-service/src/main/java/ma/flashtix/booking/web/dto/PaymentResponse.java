package ma.flashtix.booking.web.dto;

import java.math.BigDecimal;
import ma.flashtix.booking.domain.PaymentOutcome;

/** La commande elle-même ne change de statut qu'à la réception du message Kafka de Payment. */
public record PaymentResponse(Long bookingId, PaymentOutcome payment, BigDecimal amount) {
}
