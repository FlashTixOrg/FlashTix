package ma.flashtix.catalog.web.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import ma.flashtix.catalog.domain.Event;
import ma.flashtix.catalog.domain.EventCategory;
import ma.flashtix.catalog.domain.EventStatus;

/**
 * Booking lit {@code title}, {@code eventDate}, {@code city} et {@code price}.
 *
 * @param price  prix unique, null si les catégories ont des prix différents (voir ticketCategories)
 * @param reason motif du refus ou de la suspension
 */
public record EventDetail(Long id, String title, String description, EventCategory category, String city, String venue,
                          LocalDateTime eventDate, LocalDateTime salesOpenAt, boolean flashSale, EventStatus status,
                          String reason, Integer capacity, BigDecimal price, List<Ticket> ticketCategories,
                          String coverPhotoUrl) {

    /** @param available places restantes, à titre indicatif ; null tant que l'événement n'est pas publié */
    public record Ticket(String code, String name, BigDecimal price, int capacity, Long available, List<String> seats) {
    }

    public static EventDetail of(Event e) {
        return new EventDetail(e.getId(), e.getTitle(), e.getDescription(), e.getCategory(), e.getCity(), e.getVenue(),
                e.getEventDate(), e.getSalesOpenAt(), e.isFlashSale(), e.getStatus(), e.getReason(), e.getCapacity(),
                e.getSinglePrice(), e.getTicketCategories().stream()
                        .map(c -> new Ticket(c.getCode(), c.getName(), c.getPrice(), c.getCapacity(), c.getAvailable(), c.getSeats()))
                        .toList(), e.getCoverPhotoUrl());
    }
}
