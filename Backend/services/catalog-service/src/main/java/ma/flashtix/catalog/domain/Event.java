package ma.flashtix.catalog.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "events")
public class Event {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String title;
    private String city;
    private LocalDateTime eventDate;
    private Integer capacity;
    private Double price;

    @org.hibernate.annotations.Formula("""
            (select case when s.is_full then 'COMPLET' else 'DISPONIBLE' end
             from catalog_stock_state s where s.event_id = id)
            """)
    private String stockStatus;

    public String getStockStatus() { return stockStatus; }

    // Constructeur vide obligatoire
    public Event() {}

    // Getters et Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public LocalDateTime getEventDate() { return eventDate; }
    public void setEventDate(LocalDateTime eventDate) { this.eventDate = eventDate; }
    public Integer getCapacity() { return capacity; }
    public void setCapacity(Integer capacity) { this.capacity = capacity; }
    public Double getPrice() { return price; }
    public void setPrice(Double price) { this.price = price; }
}