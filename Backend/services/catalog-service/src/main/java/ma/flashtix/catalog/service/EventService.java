package ma.flashtix.catalog.service;

import ma.flashtix.catalog.web.dto.EventSummary;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import ma.flashtix.catalog.client.BookingClient;
import ma.flashtix.catalog.client.InventoryClient;
import ma.flashtix.catalog.client.InventoryClient.StockCategory;
import ma.flashtix.catalog.client.PaymentClient;
import ma.flashtix.catalog.domain.Event;
import ma.flashtix.catalog.domain.EventRepository;
import ma.flashtix.catalog.domain.EventStatus;
import ma.flashtix.catalog.domain.OrganizerRepository;
import ma.flashtix.catalog.domain.OrganizerStatus;
import ma.flashtix.catalog.domain.TicketCategory;
import ma.flashtix.catalog.web.dto.EventDetail;
import ma.flashtix.catalog.web.dto.EventRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

/** Cycle de vie d'un événement : l'organisateur crée et soumet, l'administrateur valide, EventJobs ouvre et ferme. */
@Service
public class EventService {

    private static final Logger log = LoggerFactory.getLogger(EventService.class);
    /** L'ouverture des ventes précède l'événement d'au moins une heure. */
    private static final Duration MIN_SALES_TIME = Duration.ofHours(1);

    private final EventRepository events;
    private final OrganizerRepository organizers;
    private final InventoryClient inventory;
    private final PaymentClient payment;
    private final BookingClient booking;
    private final EventSearch search;
    private final TransactionTemplate transaction;

    public EventService(EventRepository events, OrganizerRepository organizers, InventoryClient inventory,
                        PaymentClient payment, BookingClient booking, EventSearch search, TransactionTemplate transaction) {
        this.events = events;
        this.organizers = organizers;
        this.inventory = inventory;
        this.payment = payment;
        this.booking = booking;
        this.search = search;
        this.transaction = transaction;
    }

    /** Un événement non public n'est montré qu'à son organisateur et aux administrateurs ; 404 pour les autres. */
    @Transactional(readOnly = true)
    public EventDetail find(Long id, String userId, boolean admin) {
        return EventDetail.of(visibleEvent(id, userId, admin));
    }

    Event visibleEvent(Long id, String userId, boolean admin) {
        return events.findById(id)
                .filter(e -> e.isVisible() || admin || (userId != null && userId.equals(e.getOrganizerId())))
                .orElseThrow(EventService::notFound);
    }

    @Transactional(readOnly = true)
    public List<EventDetail> findMine(String organizerId) {
        return events.findByOrganizerIdOrderByEventDate(organizerId).stream().map(EventDetail::of).toList();
    }

    public List<EventSummary> featured() {
        List<Event> available = events.findAvailableForHero(LocalDateTime.now());
        if (available.isEmpty()) return List.of();

        Map<Long, Long> sold = new LinkedHashMap<>();
        if (available.size() > 1) {
            try {
                booking.ranking(available.stream().map(Event::getId).toList())
                        .forEach(row -> sold.put(row.eventId(), row.ticketsSold()));
            } catch (org.springframework.web.client.RestClientException | IllegalStateException e) {
                log.warn("Classement des événements indisponible : {}", e.getMessage());
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Classement indisponible", e);
            }
        }
        return available.stream()
                .sorted(Comparator.<Event>comparingLong(e -> sold.getOrDefault(e.getId(), 0L))
                        .reversed().thenComparing(Event::getEventDate).thenComparing(Event::getId))
                .limit(3)
                .map(EventSummary::of)
                .toList();
    }

    public List<BookingClient.Sales> sales(String organizerId) {
        List<Long> ids = events.findIdsByOrganizerId(organizerId);
        if (ids.isEmpty()) return List.of();
        try {
            return booking.sales(ids);
        } catch (org.springframework.web.client.RestClientException | IllegalStateException e) {
            log.warn("Statistiques Booking indisponibles : {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Statistiques indisponibles", e);
        }
    }

    @Transactional(readOnly = true)
    public List<EventDetail> findPending() {
        return events.findByStatusOrderBySalesOpenAt(EventStatus.EN_ATTENTE).stream().map(EventDetail::of).toList();
    }

    @Transactional
    public EventDetail create(String organizerId, EventRequest request) {
        requireApproved(organizerId);
        Event event = new Event(organizerId);
        describe(event, request);
        return EventDetail.of(events.saveAndFlush(event));
    }

    @Transactional
    public EventDetail update(String organizerId, Long id, EventRequest request) {
        Event event = editableDraft(organizerId, id);
        describe(event, request);
        return EventDetail.of(events.saveAndFlush(event));
    }

    Event editableDraft(String organizerId, Long id) {
        Event event = owned(organizerId, id);
        if (event.getStatus() != EventStatus.BROUILLON) {
            throw conflict("Seul un brouillon peut être modifié");
        }
        return event;
    }

    @Transactional
    public EventDetail submit(String organizerId, Long id) {
        requireApproved(organizerId);
        Event event = owned(organizerId, id);
        requireSalesTime(event);
        require(event.submit(), "Événement déjà soumis ou publié");
        return EventDetail.of(event);
    }

    /** Crée le stock dans Inventory puis publie. Si Inventory ne répond pas, l'événement reste EN_ATTENTE. */
    public EventDetail approve(Long id) {
        return change(id, event -> {
            require(event.getStatus() == EventStatus.EN_ATTENTE, "Seul un événement en attente peut être validé");
            requireApproved(event.getOrganizerId());
            requireSalesTime(event);
            createStock(event);
            return event.publish();
        }, "Seul un événement en attente peut être validé");
    }

    public EventDetail reject(Long id, String reason) {
        return change(id, e -> e.reject(reason), "Seul un événement en attente peut être refusé");
    }

    public EventDetail suspend(Long id, String reason) {
        return change(id, e -> e.suspend(reason), "Seul un événement publié peut être suspendu");
    }

    public EventDetail resume(Long id) {
        return change(id, e -> e.resume(LocalDateTime.now()), "Cet événement n'est pas suspendu");
    }

    /** Les remboursements partent tout de suite ; si Payment ou Booking ne répond pas, EventJobs réessaie. */
    public EventDetail cancel(Long id) {
        EventDetail cancelled = change(id, Event::cancel, "Seul un événement publié ou suspendu peut être annulé");
        try {
            requestRefunds(id);
        } catch (RuntimeException e) {
            log.warn("Remboursements de l'événement {} reportés : {}", id, e.getMessage());
        }
        return cancelled;
    }

    /**
     * Hors transaction pendant les appels réseau ; les répéter est sans effet. Payment d'abord : Booking
     * affiche les commandes comme remboursées dès qu'il est prévenu.
     */
    void requestRefunds(Long id) {
        payment.cancelEvent(id);
        booking.cancelEvent(id);
        transaction.executeWithoutResult(tx -> events.lockById(id).ifPresent(Event::refundsDone));
    }

    private void createStock(Event event) {
        List<StockCategory> plan = event.getTicketCategories().stream()
                .map(c -> new StockCategory(c.getCode(), c.getCapacity(), c.getSeats())).toList();
        try {
            inventory.createStock(event.getId(), plan);
        } catch (HttpClientErrorException.Conflict e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Inventory a déjà un stock différent pour cet événement", e);
        } catch (RuntimeException e) {
            log.warn("Stock de l'événement {} non créé", event.getId(), e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Inventory est indisponible, réessayez", e);
        }
    }

    private EventDetail change(Long id, Predicate<Event> transition, String refusal) {
        EventDetail result = transaction.execute(tx -> {
            Event event = events.lockById(id).orElseThrow(EventService::notFound);
            require(transition.test(event), refusal);
            return EventDetail.of(event);
        });
        search.refresh();
        return result;
    }

    private static void describe(Event event, EventRequest r) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (r.salesOpenAt().isAfter(r.eventDate().minus(MIN_SALES_TIME))) {
            errors.put("salesOpenAt", "doit précéder l'événement d'au moins une heure");
        }
        Set<String> codes = new HashSet<>();
        if (!r.ticketCategories().stream().allMatch(c -> codes.add(c.code()))) {
            errors.put("ticketCategories", "chaque code doit être unique");
        }
        validateSeatPlan(r.ticketCategories(), errors);
        if (!errors.isEmpty()) {
            throw new InvalidEventException(errors);
        }
        event.describe(r.title().trim(), r.description(), r.category(), r.city().trim(), r.venue().trim(),
                r.eventDate(), r.salesOpenAt(), r.flashSale(), r.ticketCategories().stream()
                        .map(c -> new TicketCategory(c.code(), c.name(), c.price(), c.capacity(), c.seats())).toList());
    }

    private static void validateSeatPlan(List<EventRequest.Ticket> categories, Map<String, String> errors) {
        Set<String> seats = new HashSet<>();
        for (int index = 0; index < categories.size(); index++) {
            EventRequest.Ticket category = categories.get(index);
            if (category.seats().isEmpty()) {
                continue;
            }
            String field = "ticketCategories[" + index + "].seats";
            if (category.seats().size() != category.capacity()) {
                errors.put(field, "Le nombre de numéros doit correspondre au nombre de places du tarif.");
                continue;
            }
            if (!category.seats().stream().allMatch(seat -> !seat.startsWith("@ga:") && seats.add(seat))) {
                errors.put(field, "Chaque numéro doit être unique dans l’événement et sans préfixe @ga:.");
            }
        }
    }

    /** Un brouillon a pu vieillir depuis sa création. */
    private static void requireSalesTime(Event event) {
        require(event.getEventDate().isAfter(LocalDateTime.now().plus(MIN_SALES_TIME)),
                "La date de l'événement est passée ou trop proche");
    }

    private void requireApproved(String organizerId) {
        if (!organizers.existsByIdAndStatus(organizerId, OrganizerStatus.VALIDE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte organisateur non validé");
        }
    }

    private Event owned(String organizerId, Long id) {
        Event event = events.lockById(id).orElseThrow(EventService::notFound);
        if (!organizerId.equals(event.getOrganizerId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cet événement appartient à un autre organisateur");
        }
        return event;
    }

    private static void require(boolean allowed, String message) {
        if (!allowed) {
            throw conflict(message);
        }
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Événement introuvable");
    }
}
