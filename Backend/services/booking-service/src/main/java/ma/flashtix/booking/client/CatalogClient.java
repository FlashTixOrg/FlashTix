package ma.flashtix.booking.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.reactive.function.client.WebClient;

@Service
public class CatalogClient {

    private final WebClient webClient;

    public CatalogClient(WebClient.Builder webClientBuilder) {
        // "catalog-service" correspond au spring.application.name du Catalog
        this.webClient = webClientBuilder
                .baseUrl("http://catalog-service")
                .build();
    }

    @Retry(name = "catalog")
    @CircuitBreaker(name = "catalog", fallbackMethod = "fallback")
    public Map<String, Object> getEvent(Long id) {
        return webClient.get()
                .uri("/api/events/{id}", id)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .block(); // On bloque volontairement car on est dans un Controller MVC (pas réactif)
    }

    // La méthode fallback DOIT avoir la même signature + une exception à la fin
    public Map<String, Object> fallback(Long id, Exception e) {
        return Map.of("error", "Le service catalogue est indisponible", "id", id);
    }
}