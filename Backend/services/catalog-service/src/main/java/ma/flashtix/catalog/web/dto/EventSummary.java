package ma.flashtix.catalog.web.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import ma.flashtix.catalog.domain.Event;
import ma.flashtix.catalog.domain.EventCategory;
import ma.flashtix.catalog.domain.EventStatus;

public record EventSummary(Long id, String title, EventCategory category, String city, String venue,
                           LocalDateTime eventDate, LocalDateTime salesOpenAt, boolean flashSale,
                           EventStatus status, BigDecimal minPrice, String coverPhotoUrl) {

    public static EventSummary of(Event e) {
        return new EventSummary(e.getId(), e.getTitle(), e.getCategory(), e.getCity(), e.getVenue(), e.getEventDate(),
                e.getSalesOpenAt(), e.isFlashSale(), e.getStatus(), e.getMinPrice(), e.getCoverPhotoUrl());
    }
}
