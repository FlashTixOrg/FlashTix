package ma.flashtix.catalog.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "catalog_stock_state")
public class CatalogStockState {
    @Id
    @Column(name = "event_id")
    private Long eventId;
    private long revision;
    @Column(name = "is_full")
    private boolean full;
}
