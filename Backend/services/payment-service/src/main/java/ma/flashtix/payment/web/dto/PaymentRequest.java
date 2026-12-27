package ma.flashtix.payment.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Mêmes champs que PaymentGateway.PaymentRequest dans Booking.
 *
 * @param resultOnly le délai est passé : renvoyer le résultat connu, ou refuser définitivement sans débiter
 */
public record PaymentRequest(
        @NotBlank @Size(max = 100) String idempotencyKey,
        @NotNull Long bookingId,
        String clientId,
        @NotBlank String clientEmail,
        String clientName,
        @NotNull Long eventId,
        String eventTitle,
        LocalDateTime eventDate,
        String eventCity,
        @Min(1) @Max(4) int quantity,
        List<String> seats,
        String category,
        @NotNull @PositiveOrZero BigDecimal amount,
        boolean resultOnly) {
}
