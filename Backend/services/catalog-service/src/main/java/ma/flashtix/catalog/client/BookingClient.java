package ma.flashtix.catalog.client;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class BookingClient {

    private final RestClient http;

    public BookingClient(RestClient.Builder serviceRestClientBuilder) {
        this.http = serviceRestClientBuilder.clone().baseUrl("http://booking-service").build();
    }

    public record CategorySales(String code, String name, long ticketsSold, BigDecimal revenue) {
    }

    public record DailySales(LocalDate day, long ticketsSold) {
    }

    public record Sales(Long eventId, long ticketsSold, long reservations, BigDecimal revenue,
                        List<CategorySales> categories, List<DailySales> daily) {
    }

    public record Ranking(Long eventId, long ticketsSold) {
    }

    public List<Ranking> ranking(List<Long> eventIds) {
        return http.post().uri("/internal/bookings/sales/ranking").body(eventIds).retrieve()
                .body(new ParameterizedTypeReference<List<Ranking>>() {});
    }

    public List<Sales> sales(List<Long> eventIds) {
        return http.post().uri("/internal/bookings/sales").body(eventIds).retrieve()
                .body(new ParameterizedTypeReference<List<Sales>>() {});
    }

    /** Ferme les commandes payées de l'événement, à appeler après Payment. Le répéter est sans effet. */
    public void cancelEvent(Long eventId) {
        http.put().uri("/internal/bookings/events/{id}/cancellation", eventId).retrieve().toBodilessEntity();
    }
}
