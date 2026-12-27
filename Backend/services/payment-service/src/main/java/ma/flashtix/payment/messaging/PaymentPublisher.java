package ma.flashtix.payment.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import ma.flashtix.payment.config.KafkaTopics;
import ma.flashtix.payment.domain.Payment;
import ma.flashtix.payment.domain.PaymentRepository;
import ma.flashtix.payment.messaging.event.PaymentFailedEvent;
import ma.flashtix.payment.messaging.event.PaymentSucceededEvent;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Envoie les résultats enregistrés. Si Kafka est arrêté, le message reste en base et repart plus tard :
 * un paiement n'est jamais perdu. Il peut arriver deux fois, les consommateurs ignorent les doublons.
 */
@Component
public class PaymentPublisher {

    private static final long TIMEOUT_SECONDS = 10;

    private final PaymentRepository payments;
    private final KafkaTemplate<String, Object> kafka;
    private final ObjectMapper json;

    public PaymentPublisher(PaymentRepository payments, KafkaTemplate<String, Object> kafka, ObjectMapper json) {
        this.payments = payments;
        this.kafka = kafka;
        this.json = json;
    }

    /** @return false s'il n'y a plus rien à envoyer */
    @Transactional
    public boolean publishNext() {
        Optional<Payment> next = payments.lockNextUnpublished();
        next.ifPresent(payment -> {
            send(payment);
            payment.markPublished(LocalDateTime.now());
        });
        return next.isPresent();
    }

    private void send(Payment payment) {
        boolean accepted = payment.isAccepted();
        String topic = accepted ? KafkaTopics.PAYMENT_SUCCEEDED : KafkaTopics.PAYMENT_FAILED;
        try {
            Class<?> type = accepted ? PaymentSucceededEvent.class : PaymentFailedEvent.class;
            Object event = json.readValue(payment.getMessage(), type);
            kafka.send(topic, payment.getBookingId().toString(), event).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Envoi de " + topic + " interrompu", e);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Message illisible pour le paiement " + payment.getId(), e);
        } catch (Exception e) {
            throw new KafkaException(topic + " non envoyé pour le paiement " + payment.getId(), e);
        }
    }
}
