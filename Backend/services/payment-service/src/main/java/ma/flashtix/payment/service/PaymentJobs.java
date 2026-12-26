package ma.flashtix.payment.service;

import ma.flashtix.payment.messaging.PaymentPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "payment.jobs-enabled", matchIfMissing = true)
public class PaymentJobs {

    private static final Logger log = LoggerFactory.getLogger(PaymentJobs.class);
    private static final int BATCH = 500;

    private final PaymentPublisher publisher;
    private final PaymentService payments;

    public PaymentJobs(PaymentPublisher publisher, PaymentService payments) {
        this.publisher = publisher;
        this.payments = payments;
    }

    @Scheduled(fixedDelayString = "${payment.publish-interval:PT1S}")
    public void publishResults() {
        try {
            for (int i = 0; i < BATCH; i++) {
                if (!publisher.publishNext()) {
                    return;
                }
            }
        } catch (RuntimeException e) {
            log.warn("Résultats de paiement en attente d'envoi : {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${payment.refund-interval:PT1M}")
    public void refundCancelledEvents() {
        int refunded = payments.refundCancelledEvents();
        if (refunded > 0) {
            log.info("{} paiement(s) remboursé(s) après l'annulation d'un événement", refunded);
        }
    }
}
