package ma.flashtix.notification.messaging;

import ma.flashtix.notification.config.KafkaTopics;
import ma.flashtix.notification.messaging.event.EventReminderEvent;
import ma.flashtix.notification.messaging.event.HoldExpiredEvent;
import ma.flashtix.notification.messaging.event.PaymentFailedEvent;
import ma.flashtix.notification.messaging.event.PaymentSucceededEvent;
import ma.flashtix.notification.service.NotificationService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Notification réagit uniquement aux événements Kafka. Une exception ici déclenche
 * les nouvelles tentatives du DefaultErrorHandler (voir KafkaConsumerConfig).
 */
@Component
public class NotificationListeners {

    private final NotificationService notifications;

    public NotificationListeners(NotificationService notifications) {
        this.notifications = notifications;
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_SUCCEEDED)
    public void onPaymentSucceeded(PaymentSucceededEvent event) {
        notifications.sendConfirmation(event);
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_FAILED)
    public void onPaymentFailed(PaymentFailedEvent event) {
        notifications.sendPaymentFailed(event);
    }

    @KafkaListener(topics = KafkaTopics.HOLD_EXPIRED)
    public void onHoldExpired(HoldExpiredEvent event) {
        notifications.sendExpiration(event);
    }

    @KafkaListener(topics = KafkaTopics.EVENT_REMINDER)
    public void onEventReminder(EventReminderEvent event) {
        notifications.sendReminder(event);
    }
}
