package ma.flashtix.booking.messaging;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import ma.flashtix.booking.config.KafkaTopics;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.messaging.event.HoldExpiredEvent;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class HoldExpiredPublisher {

    private static final long TIMEOUT_SECONDS = 10;

    private final KafkaTemplate<String, Object> kafka;

    public HoldExpiredPublisher(KafkaTemplate<String, Object> kafka) {
        this.kafka = kafka;
    }

    /** Attend l'accusé de réception de Kafka ; lève une exception s'il n'arrive pas. */
    public void publish(Booking b, LocalDateTime expiredAt) {
        HoldExpiredEvent event = new HoldExpiredEvent(b.getId(), b.getClientId(), b.getClientEmail(),
                b.getClientName(), b.getEventId(), b.getEventTitle(), b.getSeats(), expiredAt);
        try {
            kafka.send(KafkaTopics.HOLD_EXPIRED, b.getId().toString(), event).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Envoi de hold.expired interrompu", e);
        } catch (Exception e) {
            throw new KafkaException("hold.expired non envoyé pour la commande " + b.getId(), e);
        }
    }
}
