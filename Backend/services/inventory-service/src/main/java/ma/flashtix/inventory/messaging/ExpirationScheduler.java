package ma.flashtix.inventory.messaging;

import ma.flashtix.inventory.service.AvailabilityService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "inventory.expiration.enabled", matchIfMissing = true)
public class ExpirationScheduler {
    private final ExpirationPublisher publisher;

    private final StockPublisher stocks;
    private final AvailabilityService availability;

    public ExpirationScheduler(ExpirationPublisher publisher, StockPublisher stocks, AvailabilityService availability) {
        this.publisher = publisher;
        this.stocks = stocks;
        this.availability = availability;
    }

    @Scheduled(fixedDelayString = "${inventory.availability.interval-ms:1000}")
    public void publishStockChanges() {
        for (int i = 0; i < 500; i++) {
            if (!stocks.publishNext()) break;
        }
    }

    @Scheduled(fixedDelayString = "${inventory.availability.backfill-ms:60000}")
    public void initializeLegacyStocks() {
        availability.initializeLegacyStocks();
    }

    @Scheduled(fixedDelayString = "${inventory.expiration.interval-ms:15000}")
    public void processDue() {
        publisher.expireDue();
        for (int i = 0; i < 500; i++) {
            if (!publisher.publishNext()) break;
        }
    }
}
