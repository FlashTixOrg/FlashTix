package ma.flashtix.inventory.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "inventory_stock_transitions", indexes = {
        @Index(columnList = "event_id,revision"), @Index(columnList = "published,revision")
})
public class StockTransition {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long revision;
    @Column(name = "event_id", nullable = false)
    private long eventId;
    @Column(name = "is_full")
    private boolean full;
    private boolean published;
}
