package ma.flashtix.booking.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;

/** L'événement tel que le catalogue le décrit au moment de la réservation. */
public record EventSnapshot(Long id, String title, LocalDateTime date, String city, BigDecimal unitPrice) {

    /**
     * @param validity durée pendant laquelle un billet sert encore après le début de l'événement
     * @return false si la date est inconnue
     */
    public boolean isOver(LocalDateTime now, Duration validity) {
        return date != null && !now.isBefore(date.plus(validity));
    }
}
