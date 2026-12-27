package ma.flashtix.catalog.client;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class BookingClient {

    private final RestClient http;

    public BookingClient(RestClient.Builder serviceRestClientBuilder) {
        this.http = serviceRestClientBuilder.clone().baseUrl("http://booking-service").build();
    }

    /** Ferme les commandes payées de l'événement, à appeler après Payment. Le répéter est sans effet. */
    public void cancelEvent(Long eventId) {
        http.put().uri("/internal/bookings/events/{id}/cancellation", eventId).retrieve().toBodilessEntity();
    }
}
