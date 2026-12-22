package ma.flashtix.booking.web.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingStatus;

public record BookingResponse(Long id, Long eventId, String eventTitle, int quantity, List<String> seats,
                              BigDecimal totalAmount, BookingStatus status,
                              LocalDateTime createdAt, LocalDateTime expiresAt) {

    public static BookingResponse of(Booking b) {
        return new BookingResponse(b.getId(), b.getEventId(), b.getEventTitle(), b.getQuantity(), b.getSeats(),
                b.getTotalAmount(), b.getStatus(), b.getCreatedAt(), b.getExpiresAt());
    }
}
