package ma.flashtix.inventory.messaging;

import ma.flashtix.inventory.config.KafkaTopics;
import ma.flashtix.inventory.messaging.event.PaymentFailedEvent;
import ma.flashtix.inventory.messaging.event.PaymentSucceededEvent;
import ma.flashtix.inventory.service.InventoryService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.messaging.converter.MessageConversionException;

@Component
public class PaymentListener {
    private final InventoryService inventory;

    public PaymentListener(InventoryService inventory) {
        this.inventory = inventory;
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_SUCCEEDED, groupId = "inventory-service")
    public void succeeded(PaymentSucceededEvent event) {
        requireBooking(event.bookingId());
        inventory.paymentSucceeded(event.bookingId(), event.eventId(), event.paymentId());
    }

    private void requireBooking(Long bookingId) {
        if (bookingId == null || bookingId <= 0) throw new MessageConversionException("bookingId invalide");
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_FAILED, groupId = "inventory-service")
    public void failed(PaymentFailedEvent event) {
        requireBooking(event.bookingId());
        inventory.paymentFailed(event.bookingId(), event.eventId());
    }
}
