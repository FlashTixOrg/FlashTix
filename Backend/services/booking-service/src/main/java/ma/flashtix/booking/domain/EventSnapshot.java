package ma.flashtix.booking.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * L'événement et la catégorie choisie, tels que le catalogue les décrit au moment de la réservation.
 *
 * @param categoryCode code connu d'Inventory ; null si le catalogue ne donne pas de catégories
 */
public record EventSnapshot(Long id, String title, LocalDateTime date, String city, BigDecimal unitPrice,
                            String categoryCode, String categoryName) {

    public EventSnapshot(Long id, String title, LocalDateTime date, String city, BigDecimal unitPrice) {
        this(id, title, date, city, unitPrice, null, null);
    }

    /**
     * @param validity durée pendant laquelle un billet sert encore après le début de l'événement
     * @return false si la date est inconnue
     */
    public boolean isOver(LocalDateTime now, Duration validity) {
        return date != null && !now.isBefore(date.plus(validity));
    }
}
