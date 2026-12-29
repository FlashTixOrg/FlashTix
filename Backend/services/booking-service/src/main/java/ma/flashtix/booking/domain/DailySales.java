package ma.flashtix.booking.domain;

import java.time.LocalDate;

public record DailySales(Long eventId, LocalDate day, long ticketsSold) {
}
