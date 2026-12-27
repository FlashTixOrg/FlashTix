package ma.flashtix.booking.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Gardé en base : une confirmation peut arriver par Kafka après l'annulation de l'événement. */
@Entity
@Table(name = "cancelled_events")
public class CancelledEvent {

    @Id
    private Long eventId;

    /** Réservé à JPA. */
    protected CancelledEvent() {}

    public CancelledEvent(Long eventId) {
        this.eventId = eventId;
    }
}
