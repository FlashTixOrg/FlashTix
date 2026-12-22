package ma.flashtix.booking.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "bookings")
public class Booking {

    /** Durée du verrou sur les places. */
    public static final Duration HOLD_DURATION = Duration.ofMinutes(5);
    public static final int MAX_TICKETS = 4;

    /**
     * SEQUENCE et non IDENTITY : l'identifiant est connu avant l'INSERT, ce qui permet
     * à Inventory d'enregistrer le verrou sous ce bookingId.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "bookings_seq")
    @SequenceGenerator(name = "bookings_seq", sequenceName = "bookings_seq")
    private Long id;

    /** Évite qu'un paiement et une expiration simultanés s'écrasent l'un l'autre. */
    @Version
    private Long version;

    /** Propriétaire de la commande : {@code sub} du JWT. */
    @Column(nullable = false)
    private String clientId;
    @Column(nullable = false)
    private String clientEmail;
    private String clientName;

    @Column(nullable = false)
    private Long eventId;
    private String eventTitle;

    @Column(nullable = false)
    private Integer quantity;

    /** Places numérotées (ex. "A12") ; vide en admission générale. */
    @ElementCollection
    @CollectionTable(name = "booking_seats", joinColumns = @JoinColumn(name = "booking_id"))
    @OrderColumn(name = "position")
    @Column(name = "seat_number", nullable = false)
    private List<String> seats = new ArrayList<>();

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BookingStatus status;

    @Column(nullable = false)
    private LocalDateTime createdAt;
    @Column(nullable = false)
    private LocalDateTime expiresAt;

    /** Réservé à JPA. */
    protected Booking() {}

    /**
     * Crée une commande PENDING qui expire dans 5 minutes. Le total est calculé ici, à partir
     * du prix du catalogue.
     *
     * @param seats places numérotées (une par billet), ou liste vide en admission générale
     */
    public Booking(String clientId, String clientEmail, String clientName, Long eventId, String eventTitle,
                   int quantity, List<String> seats, BigDecimal unitPrice, LocalDateTime now) {
        if (quantity < 1 || quantity > MAX_TICKETS) {
            throw new IllegalArgumentException("Le nombre de billets doit être compris entre 1 et " + MAX_TICKETS);
        }
        if (!seats.isEmpty() && (seats.size() != quantity || seats.stream().distinct().count() != quantity)) {
            throw new IllegalArgumentException("Il faut une place différente par billet");
        }
        if (unitPrice.signum() < 0) {
            throw new IllegalArgumentException("Le prix ne peut pas être négatif");
        }
        this.clientId = clientId;
        this.clientEmail = clientEmail;
        this.clientName = clientName;
        this.eventId = eventId;
        this.eventTitle = eventTitle;
        this.quantity = quantity;
        this.seats = new ArrayList<>(seats);
        this.totalAmount = unitPrice.multiply(BigDecimal.valueOf(quantity));
        this.status = BookingStatus.PENDING;
        this.createdAt = now;
        this.expiresAt = now.plus(HOLD_DURATION);
    }

    /** @return false si la commande n'était plus PENDING (rien n'est modifié) */
    public boolean confirm() { return leavePending(BookingStatus.CONFIRMED); }

    /** @return false si la commande n'était plus PENDING (rien n'est modifié) */
    public boolean cancel() { return leavePending(BookingStatus.CANCELLED); }

    /** @return false si la commande n'était plus PENDING (rien n'est modifié) */
    public boolean expire() { return leavePending(BookingStatus.EXPIRED); }

    private boolean leavePending(BookingStatus target) {
        if (status != BookingStatus.PENDING) {
            return false;
        }
        status = target;
        return true;
    }

    public Long getId() { return id; }
    public String getClientId() { return clientId; }
    public String getClientEmail() { return clientEmail; }
    public String getClientName() { return clientName; }
    public Long getEventId() { return eventId; }
    public String getEventTitle() { return eventTitle; }
    public Integer getQuantity() { return quantity; }
    public List<String> getSeats() { return List.copyOf(seats); }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public BookingStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
}
