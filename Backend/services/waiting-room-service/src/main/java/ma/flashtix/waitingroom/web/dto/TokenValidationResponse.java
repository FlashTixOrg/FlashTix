package ma.flashtix.waitingroom.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/** Réponse à Booking : le jeton d'entrée est-il valide pour ce client et cet événement ? */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenValidationResponse(boolean valid, Long eventId, String clientId, Instant expiresAt, String reason) {

    public static TokenValidationResponse invalid(String reason) {
        return new TokenValidationResponse(false, null, null, null, reason);
    }
}
