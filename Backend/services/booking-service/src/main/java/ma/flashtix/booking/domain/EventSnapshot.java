package ma.flashtix.booking.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** L'événement tel que le catalogue le décrit au moment de la réservation. */
public record EventSnapshot(Long id, String title, LocalDateTime date, String city, BigDecimal unitPrice) {
}
