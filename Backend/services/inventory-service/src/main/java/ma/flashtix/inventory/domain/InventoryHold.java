package ma.flashtix.inventory.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "inventory_holds", indexes = {
        @Index(columnList = "event_id,expires_at"),
        @Index(columnList = "released,expires_at"),
        @Index(columnList = "outcome,expiry_published_at,expires_at")
})
public class InventoryHold {
    @Id
    private Long bookingId;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    public enum Outcome { CANCELLED, SOLD, PAYMENT_FAILED, EXPIRED }

    @Enumerated(EnumType.STRING)
    private Outcome outcome;

    private String clientEmail;
    private String requestedCategory;
    @Column(name = "expiry_published_at")
    private Instant expiryPublishedAt;
    private Long latePaymentId;

    private boolean numbered;
    private boolean released;

    @ElementCollection
    @CollectionTable(name = "inventory_hold_seats", joinColumns = @JoinColumn(name = "booking_id"))
    @Column(name = "seat_number", nullable = false)
    private List<String> seats = new ArrayList<>();

    protected InventoryHold() {}

    public InventoryHold(long bookingId, long eventId, Instant expiresAt, boolean numbered, List<String> seats, String clientEmail, String requestedCategory) {
        this.requestedCategory = requestedCategory;
        this.clientEmail = clientEmail;
        this.bookingId = bookingId;
        this.eventId = eventId;
        this.expiresAt = expiresAt;
        this.numbered = numbered;
        this.seats.addAll(seats);
    }

    public boolean matches(long event, int quantity, List<String> requested, String category) {
        return java.util.Objects.equals(requestedCategory, category) && event == eventId && quantity == seats.size() && numbered == !requested.isEmpty()
                && seats.containsAll(requested);
    }

    public boolean activeAt(Instant now) { return !released && expiresAt.isAfter(now); }
    public void keepUntil(Instant deadline) { expiresAt = deadline; }
    public void finish(Outcome reason) {
        released = true;
        outcome = reason;
    }

    public boolean closed() { return released; }
    public boolean sold() { return outcome == Outcome.SOLD; }
    public void recordLatePayment(Long paymentId) { latePaymentId = paymentId; }
    public long bookingId() { return bookingId; }
    public String clientEmail() { return clientEmail; }
    public Instant expiresAt() { return expiresAt; }
    public void markPublished(Instant now) { expiryPublishedAt = now; }
    public long eventId() { return eventId; }
    public List<String> seats() { return List.copyOf(seats); }
}
