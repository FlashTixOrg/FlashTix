package ma.flashtix.catalog.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Contrat décrit dans le README d'inventory-service. */
@Component
public class InventoryClient {

    public record StockCategory(String code, int capacity, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> seats) {
        public StockCategory(String code, int capacity) {
            this(code, capacity, List.of());
        }

    }

    private record StockPlan(List<StockCategory> categories) {
    }

    private record Available(String code, long available) {
    }

    private record Availability(List<Available> categories) {
    }

    private final RestClient http;

    public InventoryClient(RestClient.Builder serviceRestClientBuilder) {
        this.http = serviceRestClientBuilder.clone().baseUrl("http://inventory-service").build();
    }

    /** Répéter le même plan est sans effet. */
    public void createStock(Long eventId, List<StockCategory> categories) {
        http.put().uri("/internal/inventory/events/{id}/stock", eventId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new StockPlan(categories))
                .retrieve().toBodilessEntity();
    }

    /** @return places restantes par code de catégorie, vide si l'événement n'a pas de stock */
    public Optional<Map<String, Long>> availability(Long eventId) {
        try {
            Availability stock = http.get().uri("/internal/inventory/events/{id}/availability", eventId)
                    .retrieve().body(Availability.class);
            return Optional.of(stock.categories().stream()
                    .collect(Collectors.toMap(Available::code, Available::available)));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }
}
