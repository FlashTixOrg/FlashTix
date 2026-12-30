package ma.flashtix.notification.messaging;

import static org.mockito.ArgumentMatchers.argThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import ma.flashtix.notification.config.KafkaTopics;
import ma.flashtix.notification.reminder.Reminder;
import ma.flashtix.notification.reminder.ReminderStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Du message Kafka à l'email, avec un Kafka embarqué et un JavaMailSender simulé. */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.consumer.group-id=notification-test",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "notification.mail-enabled=true"
})
@EmbeddedKafka(partitions = 1, topics = {
        KafkaTopics.PAYMENT_SUCCEEDED, KafkaTopics.PAYMENT_FAILED, KafkaTopics.HOLD_EXPIRED})
class NotificationFlowTest {

    @Autowired
    KafkaTemplate<String, String> kafka;

    @MockBean
    JavaMailSender mailSender;

    /** Pas de Redis ici : voir ReminderTest. */
    @MockBean
    ReminderStore reminders;

    @MockBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        clearInvocations(mailSender);
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
    }

    @Test
    void paymentSucceededSendsTicketsWithOneQrCodePerTicket() throws Exception {
        kafka.send(KafkaTopics.PAYMENT_SUCCEEDED, "101", """
                {"bookingId":101,"clientEmail":"sara@example.com","clientName":"Sara",
                 "eventId":7,"eventTitle":"Concert Tanger","eventDate":"2026-06-20T20:00:00",
                 "venue":"Tanger","amount":600,"currency":"MAD","unknownField":"ignored",
                 "tickets":[{"ticketId":"T-1","seat":"A12","category":"Tribune","price":300},
                            {"ticketId":"T-2","seat":"A13","category":"Tribune","price":300}]}
                """);

        MimeMessage sent = captureSent();
        sent.saveChanges(); // matérialise les en-têtes MIME, comme le ferait un envoi réel
        assertThat(sent.getAllRecipients()[0].toString()).isEqualTo("sara@example.com");
        assertThat(sent.getSubject()).contains("Concert Tanger");

        List<String> parts = new ArrayList<>();
        collectParts(sent.getContent(), parts);
        assertThat(parts).filteredOn(p -> p.startsWith("image/png")).hasSize(2);
        assertThat(parts).anySatisfy(p -> assertThat(p).contains("A12").contains("cid:qr-0").contains("samedi 20 juin 2026")
                .contains("/bookings/101").contains("joints à cet email en PDF"));
        assertThat(parts).filteredOn(p -> p.startsWith("application/pdf")).singleElement().asString()
                .contains("flashtix-billets-101.pdf");
    }

    @Test
    void duplicateMessageSendsOnlyOneEmail() {
        String json = """
                {"bookingId":202,"clientEmail":"ahmed@example.com","eventTitle":"Match","seats":["B1"]}
                """;
        kafka.send(KafkaTopics.HOLD_EXPIRED, "202", json);
        kafka.send(KafkaTopics.HOLD_EXPIRED, "202", json);

        verify(mailSender, after(3000).times(1)).send(any(MimeMessage.class));
    }

    @Test
    void messageWithoutEmailIsSkipped() {
        kafka.send(KafkaTopics.PAYMENT_FAILED, "303", """
                {"bookingId":303,"reason":"carte refusée"}
                """);
        verify(mailSender, after(2000).never()).send(any(MimeMessage.class));
    }

    @Test
    void paymentFailedIsSent() throws Exception {
        kafka.send(KafkaTopics.PAYMENT_FAILED, "404", """
                {"bookingId":404,"clientEmail":"sara@example.com","eventId":7,"eventTitle":"Théâtre","reason":"carte refusée"}
                """);

        assertThat(captureSent().getSubject()).contains("Échec du paiement");
    }

    @Test
    void paidBookingGetsAReminderTheDayBefore() {
        LocalDateTime eventDate = LocalDateTime.now().plusDays(10).withNano(0);
        kafka.send(KafkaTopics.PAYMENT_SUCCEEDED, "405", """
                {"bookingId":405,"clientEmail":"sara@example.com","eventTitle":"Festival","eventDate":"%s"}
                """.formatted(eventDate));

        verify(reminders, timeout(10_000)).save(
                new Reminder(405L, "sara@example.com", null, "Festival", eventDate, null),
                eventDate.minusDays(1).atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    void refundIsAnnouncedAndCancelsTicketsAndReminder() throws Exception {
        kafka.send(KafkaTopics.PAYMENT_FAILED, "406", """
                {"bookingId":406,"clientEmail":"sara@example.com","eventTitle":"Festival","amount":300,
                 "currency":"MAD","reason":"Événement annulé","refunded":true}
                """);
        MimeMessage sent = captureSent();
        assertThat(sent.getSubject()).contains("Remboursement");
        assertThat(sent.getContent().toString()).contains("300 MAD", "Événement annulé").doesNotContain("pas été débité");
        verify(reminders).remove(406L);

        // Confirmation lue après le remboursement : ni billets, ni rappel
        kafka.send(KafkaTopics.PAYMENT_SUCCEEDED, "406", """
                {"bookingId":406,"clientEmail":"sara@example.com","eventDate":"2040-01-01T20:00:00"}
                """);
        verify(mailSender, after(3000).times(1)).send(any(MimeMessage.class));
        verify(reminders, never()).save(argThat(r -> r != null && r.bookingId() == 406L), any());
    }

    private MimeMessage captureSent() {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> verify(mailSender).send(captor.capture()));
        return captor.getValue();
    }

    /** Aplatit l'arborescence MIME : "type|contenu texte" pour chaque partie feuille. */
    private static void collectParts(Object content, List<String> out) throws Exception {
        if (content instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart part = multipart.getBodyPart(i);
                Object inner = part.getContent();
                if (inner instanceof Multipart) {
                    collectParts(inner, out);
                } else {
                    out.add(part.getContentType().toLowerCase() + "|" + (inner instanceof String s ? s : ""));
                }
            }
        } else if (content instanceof String s) {
            out.add("text/html|" + s);
        }
    }
}
