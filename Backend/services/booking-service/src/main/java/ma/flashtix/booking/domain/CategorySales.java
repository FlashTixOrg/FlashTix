package ma.flashtix.booking.domain;

import java.math.BigDecimal;

public record CategorySales(Long eventId, String code, String name, long ticketsSold, BigDecimal revenue) {
}
