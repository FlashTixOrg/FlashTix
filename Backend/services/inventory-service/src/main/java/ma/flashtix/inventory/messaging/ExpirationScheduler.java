package ma.flashtix.inventory.messaging;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "inventory.expiration.enabled", matchIfMissing = true)
public class ExpirationScheduler {
    private final ExpirationPublisher publisher;

    public ExpirationScheduler(ExpirationPublisher publisher) {
        this.publisher = publisher;
    }

    @Scheduled(fixedDelayString = "${inventory.expiration.interval-ms:15000}")
    public void processDue() {
        publisher.expireDue();
        for (int i = 0; i < 500; i++) {
            if (!publisher.publishNext()) break;
        }
    }
}
