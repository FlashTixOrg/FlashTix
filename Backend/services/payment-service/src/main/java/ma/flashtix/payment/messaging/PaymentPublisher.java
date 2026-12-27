package ma.flashtix.payment.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import ma.flashtix.payment.config.KafkaTopics;
import ma.flashtix.payment.domain.CancelledEventRepository;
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
    private final CancelledEventRepository cancelledEvents;
    private final KafkaTemplate<String, Object> kafka;
    private final ObjectMapper json;

    public PaymentPublisher(PaymentRepository payments, CancelledEventRepository cancelledEvents,
                            KafkaTemplate<String, Object> kafka, ObjectMapper json) {
        this.payments = payments;
        this.cancelledEvents = cancelledEvents;
        this.kafka = kafka;
        this.json = json;
    }

    /** @return false s'il n'y a plus rien à envoyer */
    @Transactional
    public boolean publishNext() {
        Optional<Payment> next = payments.lockNextUnpublished();
        next.ifPresent(payment -> {
            if (payment.getPublishedAt() == null) {
                sendResult(payment);
                payment.markPublished(LocalDateTime.now());
            } else {
                sendRefund(payment);
                payment.markRefundPublished(LocalDateTime.now());
            }
        });
        return next.isPresent();
    }

    private void sendResult(Payment payment) {
        if (payment.isAccepted()) {
            send(KafkaTopics.PAYMENT_SUCCEEDED, payment, read(payment, PaymentSucceededEvent.class));
        } else {
            send(KafkaTopics.PAYMENT_FAILED, payment, read(payment, PaymentFailedEvent.class));
        }
    }

    /** Sur {@code payment.failed} : pour les autres services, la commande n'est plus payée. */
    private void sendRefund(Payment payment) {
        PaymentSucceededEvent paid = read(payment, PaymentSucceededEvent.class);
        String reason = cancelledEvents.existsById(payment.getEventId())
                ? "Événement annulé" : "Paiement reçu après la fermeture de la commande";
        send(KafkaTopics.PAYMENT_FAILED, payment, new PaymentFailedEvent(paid.bookingId(), paid.clientId(),
                paid.clientEmail(), paid.clientName(), paid.eventId(), paid.eventTitle(), paid.amount(),
                paid.currency(), reason, true));
    }

    private <T> T read(Payment payment, Class<T> type) {
        try {
            return json.readValue(payment.getMessage(), type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Message illisible pour le paiement " + payment.getId(), e);
        }
    }

    private void send(String topic, Payment payment, Object event) {
        try {
            kafka.send(topic, payment.getBookingId().toString(), event).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Envoi de " + topic + " interrompu", e);
        } catch (Exception e) {
            throw new KafkaException(topic + " non envoyé pour le paiement " + payment.getId(), e);
        }
    }
}
