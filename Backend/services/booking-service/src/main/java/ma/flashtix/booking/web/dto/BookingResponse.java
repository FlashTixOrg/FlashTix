package ma.flashtix.booking.web.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingStatus;

public record BookingResponse(Long id, Long eventId, String eventTitle, LocalDateTime eventDate, String eventCity,
                              int quantity, List<String> seats, BigDecimal totalAmount, BookingStatus status,
                              boolean ticketUsable, LocalDateTime createdAt, LocalDateTime expiresAt) {

    public static BookingResponse of(Booking b, boolean ticketUsable) {
        return new BookingResponse(b.getId(), b.getEventId(), b.getEventTitle(), b.getEventDate(), b.getEventCity(),
                b.getQuantity(), b.getSeats(), b.getTotalAmount(), b.getStatus(), ticketUsable, b.getCreatedAt(), b.getExpiresAt());
    }
}
