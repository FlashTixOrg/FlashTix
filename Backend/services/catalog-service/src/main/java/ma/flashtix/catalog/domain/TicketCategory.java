package ma.flashtix.catalog.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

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

    @ElementCollection
    @CollectionTable(name = "catalog_ticket_category_seats", joinColumns = @JoinColumn(name = "ticket_category_id"))
    @OrderColumn(name = "seat_position")
    @Column(name = "seat_number", nullable = false)
    private List<String> seats = new ArrayList<>();

    /** Dernière valeur lue chez Inventory, indicative : seul le verrou de réservation fait foi. */
    private Long available;

    protected TicketCategory() {
    }

    public TicketCategory(String code, String name, BigDecimal price, int capacity) {
        this(code, name, price, capacity, List.of());
    }

    public TicketCategory(String code, String name, BigDecimal price, int capacity, List<String> seats) {
        this.seats.addAll(seats);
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
    public List<String> getSeats() { return List.copyOf(seats); }
    public Long getAvailable() { return available; }
}
