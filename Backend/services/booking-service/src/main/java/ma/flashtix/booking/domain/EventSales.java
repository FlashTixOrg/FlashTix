package ma.flashtix.booking.domain;

import java.math.BigDecimal;

public record EventSales(Long eventId, long ticketsSold, long reservations, BigDecimal revenue) {
}
