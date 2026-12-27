package ma.flashtix.catalog.service;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import ma.flashtix.catalog.domain.Event;
import ma.flashtix.catalog.domain.EventRepository;
import ma.flashtix.catalog.domain.EventStatus;
import ma.flashtix.catalog.domain.TicketCategory;
import ma.flashtix.catalog.web.dto.EventPage;
import ma.flashtix.catalog.web.dto.EventSummary;
import ma.flashtix.catalog.web.dto.SearchFilter;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/** Recherche publique, gardée 60 s en cache : pendant une vente flash, PostgreSQL n'est presque pas sollicité. */
@Service
public class EventSearch {

    public static final String CACHE = "event-search";
    private static final int PAGE_SIZE = 12;

    private final EventRepository events;

    public EventSearch(EventRepository events) {
        this.events = events;
    }

    @Cacheable(cacheNames = CACHE, key = "#filter.toString()")
    public EventPage search(SearchFilter filter) {
        Page<Event> found = events.findAll(matching(filter),
                PageRequest.of(filter.page(), PAGE_SIZE, Sort.by("eventDate", "id")));
        return new EventPage(found.map(EventSummary::of).getContent(), filter.page(), found.getTotalPages(),
                found.getTotalElements());
    }

    /** À appeler après la validation en base d'un changement visible dans la liste. */
    @CacheEvict(cacheNames = CACHE, allEntries = true)
    public void refresh() {
        // l'annotation fait le travail
    }

    private static Specification<Event> matching(SearchFilter f) {
        return (event, query, cb) -> {
            List<Predicate> and = new ArrayList<>();
            and.add(event.get("status").in(EventStatus.VISIBLE));
            if (f.city() != null) {
                and.add(cb.equal(cb.lower(event.get("city")), f.city()));
            }
            if (f.category() != null) {
                and.add(cb.equal(event.get("category"), f.category()));
            }
            if (f.from() != null) {
                and.add(cb.greaterThanOrEqualTo(event.get("eventDate"), f.from().atStartOfDay()));
            }
            if (f.to() != null) {
                and.add(cb.lessThan(event.get("eventDate"), f.to().plusDays(1).atStartOfDay()));
            }
            if (f.minPrice() != null || f.maxPrice() != null) {
                // Au moins un tarif de l'événement est dans la fourchette
                Subquery<Integer> ticket = query.subquery(Integer.class);
                Root<Event> same = ticket.correlate(event);
                var price = same.<Event, TicketCategory>join("ticketCategories").<BigDecimal>get("price");
                List<Predicate> range = new ArrayList<>();
                if (f.minPrice() != null) {
                    range.add(cb.greaterThanOrEqualTo(price, f.minPrice()));
                }
                if (f.maxPrice() != null) {
                    range.add(cb.lessThanOrEqualTo(price, f.maxPrice()));
                }
                ticket.select(cb.literal(1)).where(range.toArray(Predicate[]::new));
                and.add(cb.exists(ticket));
            }
            return cb.and(and.toArray(Predicate[]::new));
        };
    }
}
