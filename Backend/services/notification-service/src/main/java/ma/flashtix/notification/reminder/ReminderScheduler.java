package ma.flashtix.notification.reminder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import ma.flashtix.notification.config.NotificationProperties;
import ma.flashtix.notification.messaging.event.PaymentSucceededEvent;
import ma.flashtix.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Programme un rappel par commande payée, puis l'envoie {@code notification.reminder-before} avant l'événement. */
@Component
public class ReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReminderScheduler.class);
    private static final Duration RETRY_AFTER = Duration.ofMinutes(5);
    private static final int BATCH = 100;

    private final ReminderStore store;
    private final NotificationService notifications;
    private final Duration reminderBefore;

    public ReminderScheduler(ReminderStore store, NotificationService notifications, NotificationProperties props) {
        this.store = store;
        this.notifications = notifications;
        this.reminderBefore = props.reminderBefore();
    }

    /** Pas de rappel pour un achat tardif : la confirmation vient de partir. */
    public void schedule(PaymentSucceededEvent event) {
        if (event.bookingId() == null || event.clientEmail() == null || event.clientEmail().isBlank()
                || event.eventDate() == null) {
            return;
        }
        LocalDateTime sendAt = event.eventDate().minus(reminderBefore);
        if (sendAt.isAfter(LocalDateTime.now())) {
            store.save(Reminder.of(event), sendAt.atZone(ZoneId.systemDefault()).toInstant());
        }
    }

    /** Commande remboursée. Sans effet s'il n'y a pas de rappel. */
    public void cancel(Long bookingId) {
        if (bookingId != null) {
            store.remove(bookingId);
        }
    }

    @Scheduled(initialDelayString = "${notification.reminder-interval:PT1M}",
            fixedDelayString = "${notification.reminder-interval:PT1M}")
    public void sendDue() {
        for (Reminder reminder : store.claimDue(Instant.now(), RETRY_AFTER, BATCH)) {
            try {
                // Service arrêté trop longtemps : un rappel après le début n'a plus de sens.
                if (reminder.eventDate().isAfter(LocalDateTime.now())) {
                    notifications.sendReminder(reminder);
                }
                store.remove(reminder.bookingId());
            } catch (RuntimeException e) {
                log.warn("Rappel de la commande {} non envoyé, nouvel essai dans {} min",
                        reminder.bookingId(), RETRY_AFTER.toMinutes(), e);
            }
        }
    }
}
