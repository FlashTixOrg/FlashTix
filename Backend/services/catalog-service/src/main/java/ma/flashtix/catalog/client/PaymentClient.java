package ma.flashtix.catalog.client;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class PaymentClient {

    private final RestClient http;

    public PaymentClient(RestClient.Builder serviceRestClientBuilder) {
        this.http = serviceRestClientBuilder.clone().baseUrl("http://payment-service").build();
    }

    /** Rembourse tous les paiements de l'événement et refuse les suivants. Le répéter est sans effet. */
    public void cancelEvent(Long eventId) {
        http.put().uri("/internal/payments/events/{id}/cancellation", eventId).retrieve().toBodilessEntity();
    }
}
