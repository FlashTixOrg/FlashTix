package ma.flashtix.catalog.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.hibernate.annotations.Formula;

/** Chaque changement de statut passe par une méthode, qui renvoie false si le statut actuel ne le permet pas. */
@Entity
@Table(name = "events", indexes = {@Index(columnList = "status,eventDate"), @Index(columnList = "organizerId")})
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    /** {@code sub} du jeton Keycloak de l'organisateur propriétaire. */
    private String organizerId;

    private String title;
    @Column(length = 4000)
    private String description;
    @Enumerated(EnumType.STRING)
    private EventCategory category;
    private String city;
    private String venue;
    private LocalDateTime eventDate;
    private LocalDateTime salesOpenAt;
    private Boolean flashSale;

    @Enumerated(EnumType.STRING)
    private EventStatus status;
    /** Motif du refus ou de la suspension par l'administrateur. */
    private String reason;

    @Formula("exists (select 1 from event_photos cover where cover.event_id = id)")
    private boolean hasCoverPhoto;

    private Integer capacity;
    /** Prix le plus bas, pour la liste. */
    @Column(name = "price")
    private BigDecimal minPrice;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "event_id")
    @OrderBy("id")
    private List<TicketCategory> ticketCategories = new ArrayList<>();

    /** Annulé, mais Payment n'a pas encore confirmé les remboursements. */
    private Boolean refundPending;

    protected Event() {
    }

    public Event(String organizerId) {
        this.organizerId = organizerId;
        this.status = EventStatus.BROUILLON;
    }

    public void describe(String title, String description, EventCategory category, String city, String venue,
                         LocalDateTime eventDate, LocalDateTime salesOpenAt, boolean flashSale,
                         List<TicketCategory> tickets) {
        this.title = title;
        this.description = description;
        this.category = category;
        this.city = city;
        this.venue = venue;
        this.eventDate = eventDate;
        this.salesOpenAt = salesOpenAt;
        this.flashSale = flashSale;
        this.ticketCategories.clear();
        this.ticketCategories.addAll(tickets);
        this.capacity = tickets.stream().mapToInt(TicketCategory::getCapacity).sum();
        this.minPrice = tickets.stream().map(TicketCategory::getPrice).min(BigDecimal::compareTo).orElseThrow();
    }

    public String getCoverPhotoUrl() {
        return hasCoverPhoto ? "/api/events/" + id + "/photo" : null;
    }

    public boolean submit() {
        return move(status == EventStatus.BROUILLON, EventStatus.EN_ATTENTE, null);
    }

    /** À appeler une fois le stock créé dans Inventory. Les ventes ouvrent plus tard, à l'heure prévue. */
    public boolean publish() {
        if (!move(status == EventStatus.EN_ATTENTE, EventStatus.PUBLIE, null)) {
            return false;
        }
        ticketCategories.forEach(c -> c.setAvailable((long) c.getCapacity()));
        return true;
    }

    /** Refusé : l'organisateur peut corriger et soumettre à nouveau. */
    public boolean reject(String reason) {
        return move(status == EventStatus.EN_ATTENTE, EventStatus.BROUILLON, reason);
    }

    public boolean suspend(String reason) {
        return move(EventStatus.VISIBLE.contains(status), EventStatus.SUSPENDU, reason);
    }

    public boolean resume(LocalDateTime now) {
        return move(status == EventStatus.SUSPENDU,
                salesOpenAt.isAfter(now) ? EventStatus.PUBLIE : EventStatus.VENTES_OUVERTES, null);
    }

    public boolean cancel() {
        if (!move(EventStatus.ACTIVE.contains(status), EventStatus.ANNULE, null)) {
            return false;
        }
        refundPending = true;
        return true;
    }

    public void refundsDone() {
        refundPending = false;
    }

    /**
     * Places restantes par code de catégorie : COMPLET quand il n'y en a plus, VENTES_OUVERTES si des places reviennent.
     *
     * @return true si le statut a changé
     */
    public boolean updateStock(Map<String, Long> available) {
        if (status != EventStatus.VENTES_OUVERTES && status != EventStatus.COMPLET) {
            return false;
        }
        ticketCategories.forEach(c -> c.setAvailable(available.getOrDefault(c.getCode(), 0L)));
        boolean soldOut = ticketCategories.stream().allMatch(c -> c.getAvailable() == 0);
        EventStatus next = soldOut ? EventStatus.COMPLET : EventStatus.VENTES_OUVERTES;
        boolean changed = next != status;
        status = next;
        return changed;
    }

    private boolean move(boolean allowed, EventStatus next, String reason) {
        if (allowed) {
            this.status = next;
            this.reason = reason;
        }
        return allowed;
    }

    /** Prix unique, ou null si les catégories ont des prix différents : il n'y a alors pas « un » prix à facturer. */
    public BigDecimal getSinglePrice() {
        boolean single = ticketCategories.stream().allMatch(c -> c.getPrice().compareTo(minPrice) == 0);
        return single ? minPrice : null;
    }

    public boolean isVisible() { return EventStatus.VISIBLE.contains(status); }

    public Long getId() { return id; }
    public String getOrganizerId() { return organizerId; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public EventCategory getCategory() { return category; }
    public String getCity() { return city; }
    public String getVenue() { return venue; }
    public LocalDateTime getEventDate() { return eventDate; }
    public LocalDateTime getSalesOpenAt() { return salesOpenAt; }
    public boolean isFlashSale() { return Boolean.TRUE.equals(flashSale); }
    public EventStatus getStatus() { return status; }
    public String getReason() { return reason; }
    public Integer getCapacity() { return capacity; }
    public BigDecimal getMinPrice() { return minPrice; }
    public List<TicketCategory> getTicketCategories() { return ticketCategories; }
    public boolean isRefundPending() { return Boolean.TRUE.equals(refundPending); }
}
