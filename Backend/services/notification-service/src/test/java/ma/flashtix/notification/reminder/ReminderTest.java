package ma.flashtix.notification.reminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import ma.flashtix.notification.messaging.event.PaymentSucceededEvent;
import ma.flashtix.notification.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Rappels contre un vrai Redis (Testcontainers). Ignorés si Docker n'est pas disponible. */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "notification.reminder-interval=PT1H"
})
@Testcontainers(disabledWithoutDocker = true)
class ReminderTest {

    @Container
    @ServiceConnection
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7")).withExposedPorts(6379);

    @Autowired
    ReminderScheduler scheduler;

    @Autowired
    ReminderStore store;

    @Autowired
    StringRedisTemplate redisTemplate;

    @MockBean
    NotificationService notifications;

    @MockBean
    JavaMailSender mailSender;

    @MockBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void flush() {
        redisTemplate.delete(java.util.List.of(ReminderStore.DUE, ReminderStore.DATA));
    }

    @Test
    void waitsUntilTheDayBefore() {
        LocalDateTime date = LocalDateTime.now().plusDays(3).withNano(0);
        scheduler.schedule(paid(1, date));
        scheduler.sendDue();
        verify(notifications, never()).sendReminder(any());

        Instant twoDaysLater = Instant.now().plus(Duration.ofDays(2)).plusSeconds(60);
        assertThat(store.claimDue(twoDaysLater, Duration.ofMinutes(5), 10))
                .containsExactly(new Reminder(1L, "sara@example.com", "Sara", "Concert", date, "Tanger"));
    }

    @Test
    void latePurchaseHasNoReminder() {
        scheduler.schedule(paid(2, LocalDateTime.now().plusHours(5)));
        assertThat(redisTemplate.hasKey(ReminderStore.DUE)).isFalse();
    }

    @Test
    void dueReminderIsSentOnceThenForgotten() {
        store.save(reminder(3, LocalDateTime.now().plusHours(23)), Instant.now().minusSeconds(1));
        scheduler.sendDue();
        scheduler.sendDue();
        verify(notifications, times(1)).sendReminder(any());
        assertThat(redisTemplate.hasKey(ReminderStore.DATA)).isFalse();
    }

    @Test
    void failedReminderIsKeptForLater() {
        doThrow(new IllegalStateException("SMTP indisponible")).when(notifications).sendReminder(any());
        store.save(reminder(4, LocalDateTime.now().plusHours(23)), Instant.now().minusSeconds(1));
        scheduler.sendDue();
        scheduler.sendDue(); // déjà pris : pas de nouvel essai immédiat
        verify(notifications, times(1)).sendReminder(any());
        assertThat(store.claimDue(Instant.now().plusSeconds(301), Duration.ofMinutes(5), 10)).hasSize(1);
    }

    @Test
    void startedEventIsDroppedWithoutEmail() {
        store.save(reminder(5, LocalDateTime.now().minusMinutes(1)), Instant.now().minusSeconds(1));
        scheduler.sendDue();
        verify(notifications, never()).sendReminder(any());
        assertThat(redisTemplate.hasKey(ReminderStore.DUE)).isFalse();
    }

    private static Reminder reminder(long bookingId, LocalDateTime date) {
        return Reminder.of(paid(bookingId, date));
    }

    private static PaymentSucceededEvent paid(long bookingId, LocalDateTime date) {
        return new PaymentSucceededEvent(bookingId, 1L, "c1", "sara@example.com", "Sara", 7L, "Concert", date,
                "Tanger", null, "MAD", 1, null);
    }
}
