package ma.flashtix.booking.web;

import ma.flashtix.booking.client.CatalogClient;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final CatalogClient catalogClient;

    // Injection du client via le constructeur
    public BookingController(CatalogClient catalogClient) {
        this.catalogClient = catalogClient;
    }

    @GetMapping("/event/{id}")
    public Map<String, Object> getEventForBooking(@PathVariable Long id) {
        return catalogClient.getEvent(id);
    }
}