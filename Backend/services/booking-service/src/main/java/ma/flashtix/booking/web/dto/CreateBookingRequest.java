package ma.flashtix.booking.web.dto;

import java.util.List;

/**
 * @param seats      places numérotées, absentes en admission générale
 * @param entryToken jeton de la salle d'attente (ventes flash)
 */
public record CreateBookingRequest(Long eventId, int quantity, List<String> seats, String entryToken) {

    public CreateBookingRequest {
        seats = seats == null ? List.of() : List.copyOf(seats);
    }
}
