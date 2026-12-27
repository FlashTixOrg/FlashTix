package ma.flashtix.notification.messaging;

import ma.flashtix.notification.config.KafkaTopics;
import ma.flashtix.notification.messaging.event.HoldExpiredEvent;
import ma.flashtix.notification.messaging.event.PaymentFailedEvent;
import ma.flashtix.notification.messaging.event.PaymentSucceededEvent;
import ma.flashtix.notification.reminder.ReminderScheduler;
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
    private final ReminderScheduler reminders;

    public NotificationListeners(NotificationService notifications, ReminderScheduler reminders) {
        this.notifications = notifications;
        this.reminders = reminders;
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_SUCCEEDED)
    public void onPaymentSucceeded(PaymentSucceededEvent event) {
        if (notifications.isRefunded(event.bookingId())) {
            return; // remboursement lu en premier : ces billets ne servent plus
        }
        notifications.sendConfirmation(event);
        reminders.schedule(event);
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_FAILED)
    public void onPaymentFailed(PaymentFailedEvent event) {
        if (event.refunded()) {
            reminders.cancel(event.bookingId());
            notifications.sendRefund(event);
        } else {
            notifications.sendPaymentFailed(event);
        }
    }

    @KafkaListener(topics = KafkaTopics.HOLD_EXPIRED)
    public void onHoldExpired(HoldExpiredEvent event) {
        notifications.sendExpiration(event);
    }
}
