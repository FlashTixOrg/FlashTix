package ma.flashtix.catalog.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import ma.flashtix.catalog.domain.EventCategory;

/** Tous les critères sont facultatifs. {@code toString()} sert de clé de cache. */
public record SearchFilter(String city, LocalDate from, LocalDate to, EventCategory category,
                           BigDecimal minPrice, BigDecimal maxPrice, Integer page) {

    public SearchFilter {
        city = city == null || city.isBlank() ? null : city.trim().toLowerCase(Locale.ROOT);
        page = page == null || page < 0 ? 0 : page;
    }
}
