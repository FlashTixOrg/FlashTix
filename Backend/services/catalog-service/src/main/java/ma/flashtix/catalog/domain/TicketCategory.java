package ma.flashtix.catalog.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Un tarif de l'événement, par exemple Tribune à 300 MAD. {@code code} l'identifie dans Inventory. */
@Entity
@Table(name = "ticket_categories")
public class TicketCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String name;
    private BigDecimal price;
    private int capacity;

    /** Dernière valeur lue chez Inventory, indicative : seul le verrou de réservation fait foi. */
    private Long available;

    protected TicketCategory() {
    }

    public TicketCategory(String code, String name, BigDecimal price, int capacity) {
        this.code = code;
        this.name = name;
        this.price = price;
        this.capacity = capacity;
    }

    void setAvailable(Long available) { this.available = available; }

    public String getCode() { return code; }
    public String getName() { return name; }
    public BigDecimal getPrice() { return price; }
    public int getCapacity() { return capacity; }
    public Long getAvailable() { return available; }
}
