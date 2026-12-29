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
    /** En dessous, le paiement risquerait d'aboutir après la libération des places. */
    public static final Duration MIN_TIME_TO_PAY = Duration.ofSeconds(30);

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
    /** Début de l'événement ; null si le catalogue ne le donne pas. */
    private LocalDateTime eventDate;
    private String eventCity;
    /** Catégorie de billets ; null si le catalogue n'en donne pas. */
    private String categoryCode;
    private String categoryName;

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

    private LocalDateTime confirmedAt;
    @Column(nullable = false)
    private LocalDateTime expiresAt;

    /**
     * Clé d'idempotence du premier essai de paiement, réutilisée pour tous les suivants.
     * Unique : la même clé ne peut pas « payer » deux commandes.
     */
    @Column(unique = true, length = 100)
    private String paymentKey;

    /** Null tant que Payment n'a pas répondu. */
    @Enumerated(EnumType.STRING)
    private PaymentOutcome paymentOutcome;

    /**
     * Null si rien n'est à rembourser. Colonne à part et non un statut de plus : ddl-auto ne met pas à jour
     * la liste des statuts autorisés d'une table qui existe déjà.
     */
    @Enumerated(EnumType.STRING)
    private RefundStatus refund;

    /** Réservé à JPA. */
    protected Booking() {}

    /**
     * Crée une commande PENDING qui expire dans 5 minutes. Le total est calculé ici, à partir
     * du prix du catalogue.
     *
     * @param seats places numérotées (une par billet), ou liste vide en admission générale
     */
    public Booking(String clientId, String clientEmail, String clientName, EventSnapshot event,
                   int quantity, List<String> seats, LocalDateTime now) {
        if (quantity < 1 || quantity > MAX_TICKETS) {
            throw new IllegalArgumentException("Le nombre de billets doit être compris entre 1 et " + MAX_TICKETS);
        }
        if (!seats.isEmpty() && (seats.size() != quantity || seats.stream().distinct().count() != quantity)) {
            throw new IllegalArgumentException("Il faut une place différente par billet");
        }
        if (event.unitPrice().signum() < 0) {
            throw new IllegalArgumentException("Le prix ne peut pas être négatif");
        }
        this.clientId = clientId;
        this.clientEmail = clientEmail;
        this.clientName = clientName;
        this.eventId = event.id();
        this.eventTitle = event.title();
        this.eventDate = event.date();
        this.eventCity = event.city();
        this.categoryCode = event.categoryCode();
        this.categoryName = event.categoryName();
        this.quantity = quantity;
        this.seats = new ArrayList<>(seats);
        this.totalAmount = event.unitPrice().multiply(BigDecimal.valueOf(quantity));
        this.status = BookingStatus.PENDING;
        this.createdAt = now;
        this.expiresAt = now.plus(HOLD_DURATION);
    }

    /** @return false si la commande n'était plus PENDING (rien n'est modifié) */
    public boolean confirm() {
        if (!leavePending(BookingStatus.CONFIRMED)) return false;
        confirmedAt = LocalDateTime.now();
        return true;
    }

    /** @return false si la commande n'était plus PENDING (rien n'est modifié) */
    public boolean cancel() { return leavePending(BookingStatus.CANCELLED); }

    /** @return false si la commande n'était plus PENDING (rien n'est modifié) */
    public boolean expire() { return leavePending(BookingStatus.EXPIRED); }

    /** Payée alors qu'elle était déjà fermée. Sans effet si le remboursement est déjà demandé ou fait. */
    public void requestRefund() {
        if (refund == null) {
            refund = RefundStatus.REQUESTED;
        }
    }

    public boolean isPayable(LocalDateTime now) {
        return status == BookingStatus.PENDING && !now.plus(MIN_TIME_TO_PAY).isAfter(expiresAt);
    }

    /**
     * Une commande n'est débitée qu'une fois : seule la première clé est retenue.
     *
     * @return la clé à envoyer à Payment
     */
    public String startPayment(String key) {
        if (paymentKey == null) {
            paymentKey = key;
        }
        return paymentKey;
    }

    /** Délai dépassé sans essai de paiement. Dès qu'un paiement a commencé, seul son résultat ferme la commande. */
    public boolean isOverdue(LocalDateTime now) {
        return status == BookingStatus.PENDING && paymentKey == null && !expiresAt.isAfter(now);
    }

    /**
     * Calculé, jamais enregistré : après l'événement, la commande reste CONFIRMED (elle a bien été
     * payée) mais ses billets ne servent plus.
     *
     * @param validity durée pendant laquelle un billet sert encore après le début de l'événement
     */
    public boolean isTicketUsable(LocalDateTime now, Duration validity) {
        return status == BookingStatus.CONFIRMED && (eventDate == null || now.isBefore(eventDate.plus(validity)));
    }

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
    public LocalDateTime getEventDate() { return eventDate; }
    public String getEventCity() { return eventCity; }
    public String getCategoryCode() { return categoryCode; }
    public String getCategoryName() { return categoryName; }
    public Integer getQuantity() { return quantity; }
    public List<String> getSeats() { return List.copyOf(seats); }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public BookingStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public String getPaymentKey() { return paymentKey; }
    public boolean isPaymentStarted() { return paymentKey != null; }
    public PaymentOutcome getPaymentOutcome() { return paymentOutcome; }
    public RefundStatus getRefund() { return refund; }
}
