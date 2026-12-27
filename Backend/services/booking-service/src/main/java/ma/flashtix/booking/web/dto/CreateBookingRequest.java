package ma.flashtix.booking.web.dto;

import java.util.List;

/**
 * @param category   code de la catégorie de billets, obligatoire si l'événement en a plusieurs
 * @param seats      places numérotées, absentes en admission générale
 * @param entryToken jeton de la salle d'attente (ventes flash)
 */
public record CreateBookingRequest(Long eventId, int quantity, String category, List<String> seats,
                                   String entryToken) {

    public CreateBookingRequest {
        category = category == null || category.isBlank() ? null : category;
        seats = seats == null ? List.of() : List.copyOf(seats);
    }
}
