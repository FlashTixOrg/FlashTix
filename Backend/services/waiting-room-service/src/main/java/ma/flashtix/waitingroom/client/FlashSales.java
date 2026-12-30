package ma.flashtix.waitingroom.client;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Vérifie auprès de Catalog qu'un événement est une vente flash ouverte, avant d'accepter un client dans sa file. */
@Component
public class FlashSales {

    /** Pendant un pic, une seule lecture de Catalog toutes les 10 s et par événement suffit. */
    private static final Duration REMEMBERED = Duration.ofSeconds(10);

    private final RestClient http;
    private final Clock clock;
    /** Ventes flash ouvertes seulement : un refus n'est jamais gardé, l'ouverture est donc vue tout de suite. */
    private final Map<Long, Instant> openUntil = new ConcurrentHashMap<>();

    public FlashSales(RestClient.Builder catalogRestClientBuilder, Clock clock) {
        this.http = catalogRestClientBuilder.clone().baseUrl("http://catalog-service").build();
        this.clock = clock;
    }

    record CatalogEvent(String status, Boolean flashSale) {
    }

    /** @throws ResponseStatusException 404 événement inconnu, 409 pas de file pour cet événement, 503 Catalog en panne */
    public void requireOpen(long eventId) {
        Instant known = openUntil.get(eventId);
        if (known != null && known.isAfter(clock.instant())) {
            return;
        }
        openUntil.remove(eventId);
        CatalogEvent event = find(eventId);
        // Mêmes règles que Booking : COMPLET reste accepté (une place peut se libérer),
        // et dans le doute la vente est considérée comme flash
        if (!"VENTES_OUVERTES".equals(event.status()) && !"COMPLET".equals(event.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Les ventes ne sont pas ouvertes");
        }
        if (Boolean.FALSE.equals(event.flashSale())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cet événement n'est pas une vente flash");
        }
        openUntil.put(eventId, clock.instant().plus(REMEMBERED));
    }

    private CatalogEvent find(long eventId) {
        CatalogEvent event;
        try {
            event = http.get().uri("/api/events/{id}", eventId).retrieve().body(CatalogEvent.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Événement introuvable", e);
        } catch (RestClientException | IllegalStateException e) { // en panne, ou absent d'Eureka
            throw unavailable(e);
        }
        if (event == null) {
            throw unavailable(null);
        }
        return event;
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Catalogue indisponible, réessayez", cause);
    }
}
