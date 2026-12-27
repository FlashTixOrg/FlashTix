package ma.flashtix.booking.web.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingStatus;
import ma.flashtix.booking.domain.RefundStatus;

/**
 * @param category code de la catégorie de billets
 * @param refund   REQUESTED ou DONE si le client est remboursé, sinon null
 */
public record BookingResponse(Long id, Long eventId, String eventTitle, LocalDateTime eventDate, String eventCity,
                              String category, String categoryName, int quantity, List<String> seats,
                              BigDecimal totalAmount, BookingStatus status, RefundStatus refund,
                              boolean ticketUsable, LocalDateTime createdAt, LocalDateTime expiresAt) {

    public static BookingResponse of(Booking b, boolean ticketUsable) {
        return new BookingResponse(b.getId(), b.getEventId(), b.getEventTitle(), b.getEventDate(), b.getEventCity(),
                b.getCategoryCode(), b.getCategoryName(), b.getQuantity(), b.getSeats(), b.getTotalAmount(),
                b.getStatus(), b.getRefund(), ticketUsable, b.getCreatedAt(), b.getExpiresAt());
    }
}
