package ma.flashtix.inventory.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "seats", indexes = @Index(columnList = "event_id,seat_number"))
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "seat_number", nullable = false)
    private String seatNumber; // ex: "A12"

    @Column(nullable = false)
    private String status; // "DISPONIBLE", "VENDUE" (Le verrou temporaire RÉSERVÉE sera géré dans Redis)

    @Column(name = "category_code", length = 64)
    private String categoryCode;

    public Seat() {}

    public Seat(Long eventId, String seatNumber, String status) {
        this.eventId = eventId;
        this.seatNumber = seatNumber;
        this.status = status;
    }

    // Getters et Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public String getSeatNumber() { return seatNumber; }
    public void setSeatNumber(String seatNumber) { this.seatNumber = seatNumber; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}