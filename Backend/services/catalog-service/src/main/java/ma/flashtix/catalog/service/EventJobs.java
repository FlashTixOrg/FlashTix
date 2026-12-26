package ma.flashtix.catalog.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import ma.flashtix.catalog.client.InventoryClient;
import ma.flashtix.catalog.domain.EventRepository;
import ma.flashtix.catalog.domain.EventStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Ce que le système fait tout seul. Plusieurs instances du service peuvent tourner en même temps. */
@Component
public class EventJobs {

    private static final Logger log = LoggerFactory.getLogger(EventJobs.class);

    private final EventRepository events;
    private final EventService service;
    private final EventSearch search;
    private final InventoryClient inventory;
    private final TransactionTemplate transaction;
    private final Duration eventDuration;

    public EventJobs(EventRepository events, EventService service, EventSearch search, InventoryClient inventory,
                     TransactionTemplate transaction, @Value("${catalog.event-duration:4h}") Duration eventDuration) {
        this.events = events;
        this.service = service;
        this.search = search;
        this.inventory = inventory;
        this.transaction = transaction;
        this.eventDuration = eventDuration;
    }

    /** Ouvre les ventes à l'heure prévue et ferme les événements passés. */
    @Scheduled(initialDelayString = "${catalog.sales-interval:PT10S}", fixedDelayString = "${catalog.sales-interval:PT10S}")
    public void openAndClose() {
        LocalDateTime now = LocalDateTime.now();
        int changed = transaction.execute(tx ->
                events.close(EventStatus.ACTIVE, now.minus(eventDuration)) + events.openSales(now));
        if (changed > 0) {
            search.refresh();
        }
    }

    /** Places restantes, COMPLET et retour à VENTES_OUVERTES. */
    @Scheduled(initialDelayString = "${catalog.stock-interval:PT30S}", fixedDelayString = "${catalog.stock-interval:PT30S}")
    public void readStock() {
        boolean changed = false;
        for (Long id : events.findIdsByStatusIn(EnumSet.of(EventStatus.VENTES_OUVERTES, EventStatus.COMPLET))) {
            try {
                Optional<Map<String, Long>> available = inventory.availability(id);
                if (available.isEmpty()) {
                    log.warn("Aucun stock dans Inventory pour l'événement {}", id);
                    continue;
                }
                changed |= transaction.execute(tx ->
                        events.lockById(id).map(e -> e.updateStock(available.get())).orElse(false));
            } catch (RuntimeException e) {
                log.warn("Places restantes non lues, nouvel essai au prochain passage : {}", e.getMessage());
                break; // Inventory ne répond pas : inutile d'attendre un délai par événement
            }
        }
        if (changed) {
            search.refresh();
        }
    }

    @Scheduled(initialDelayString = "${catalog.refund-interval:PT1M}", fixedDelayString = "${catalog.refund-interval:PT1M}")
    public void retryRefunds() {
        for (Long id : events.findIdsToRefund()) {
            try {
                service.requestRefunds(id);
            } catch (RuntimeException e) {
                log.warn("Remboursements de l'événement {} toujours en attente : {}", id, e.getMessage());
            }
        }
    }
}
