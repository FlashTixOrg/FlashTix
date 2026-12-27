package ma.flashtix.payment.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** Événement annulé : ses paiements sont remboursés et les suivants refusés. */
@Entity
@Table(name = "cancelled_events")
public class CancelledEvent {

    @Id
    private Long eventId;
    private LocalDateTime cancelledAt;

    protected CancelledEvent() {
    }

    public CancelledEvent(Long eventId, LocalDateTime cancelledAt) {
        this.eventId = eventId;
        this.cancelledAt = cancelledAt;
    }

    public Long getEventId() { return eventId; }
}
