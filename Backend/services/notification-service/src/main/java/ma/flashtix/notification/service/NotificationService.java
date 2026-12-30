package ma.flashtix.notification.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import ma.flashtix.notification.config.NotificationProperties;
import ma.flashtix.notification.messaging.event.HoldExpiredEvent;
import ma.flashtix.notification.messaging.event.PaymentFailedEvent;
import ma.flashtix.notification.messaging.event.PaymentSucceededEvent;
import ma.flashtix.notification.messaging.event.TicketInfo;
import ma.flashtix.notification.reminder.Reminder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

/** Construit et envoie les emails : confirmation + billets, échec, remboursement, expiration, rappel. */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'à' HH'h'mm", Locale.FRENCH);

    /** Billet prêt pour le gabarit : le QR code est référencé par {@code cid:qrContentId}. */
    public record TicketView(String ticketId, String seat, String category, BigDecimal price, String qrContentId) {
    }

    private final EmailSender emailSender;
    private final TemplateEngine templates;
    private final TicketSigner signer;
    private final QrCodeGenerator qrCodes;
    private final TicketPdfGenerator ticketPdfs;
    private final ProcessedEvents processed;
    private final NotificationProperties props;

    public NotificationService(EmailSender emailSender, TemplateEngine templates, TicketSigner signer,
                               QrCodeGenerator qrCodes, TicketPdfGenerator ticketPdfs, ProcessedEvents processed,
                               NotificationProperties props) {
        this.emailSender = emailSender;
        this.templates = templates;
        this.signer = signer;
        this.qrCodes = qrCodes;
        this.ticketPdfs = ticketPdfs;
        this.processed = processed;
        this.props = props;
    }

    public void sendConfirmation(PaymentSucceededEvent e) {
        once(NotificationType.CONFIRMATION, e.bookingId(), e.clientEmail(), bookingId -> {
            List<TicketInfo> tickets = ticketsOf(e);
            List<TicketView> views = new ArrayList<>();
            List<EmailSender.InlineImage> images = new ArrayList<>();
            List<TicketPdfGenerator.Ticket> pages = new ArrayList<>();
            for (int i = 0; i < tickets.size(); i++) {
                TicketInfo t = tickets.get(i);
                String cid = "qr-" + i;
                byte[] qr = ticketQr(t.ticketId(), bookingId, e.eventId());
                images.add(new EmailSender.InlineImage(cid, qr));
                views.add(new TicketView(t.ticketId(), t.seat(), t.category(), t.price(), cid));
                pages.add(new TicketPdfGenerator.Ticket(t.ticketId(), t.category(), t.seat(),
                        t.price() == null ? null : t.price() + " " + orDefault(e.currency(), "MAD"), qr));
            }
            List<EmailSender.Attachment> attachments = ticketsPdf(bookingId, e, pages);
            String html = render("email/confirmation", Map.ofEntries(
                    Map.entry("name", displayName(e.clientName())),
                    Map.entry("bookingId", bookingId),
                    Map.entry("eventTitle", orDefault(e.eventTitle(), "votre événement")),
                    Map.entry("eventDate", formatDate(e.eventDate())),
                    Map.entry("venue", orDefault(e.venue(), "")),
                    Map.entry("amount", e.amount() == null ? "" : e.amount()),
                    Map.entry("currency", orDefault(e.currency(), "MAD")),
                    Map.entry("tickets", views),
                    Map.entry("pdfAttached", !attachments.isEmpty()),
                    Map.entry("ticketsUrl", bookingUrl(bookingId))));
            emailSender.send(e.clientEmail(),
                    "Vos billets FlashTix – " + orDefault(e.eventTitle(), "commande n° " + bookingId), html, images,
                    attachments);
        });
    }

    /** Un PDF impossible à générer ne doit pas priver le client de son email : les QR codes y sont déjà. */
    private List<EmailSender.Attachment> ticketsPdf(Long bookingId, PaymentSucceededEvent e,
                                                    List<TicketPdfGenerator.Ticket> tickets) {
        try {
            byte[] pdf = ticketPdfs.generate(bookingId, orDefault(e.eventTitle(), "Votre événement"),
                    formatDate(e.eventDate()), e.venue(), tickets);
            return List.of(new EmailSender.Attachment("flashtix-billets-" + bookingId + ".pdf", pdf));
        } catch (RuntimeException ex) {
            log.error("PDF des billets impossible pour la commande {} : email envoyé sans pièce jointe", bookingId, ex);
            return List.of();
        }
    }

    public byte[] ticketQr(String ticketId, long bookingId, Long eventId) {
        return qrCodes.png(signer.sign(ticketId, bookingId, eventId));
    }

    public void sendPaymentFailed(PaymentFailedEvent e) {
        once(NotificationType.PAYMENT_FAILED, e.bookingId(), e.clientEmail(), bookingId -> {
            String html = render("email/payment-failed", Map.of(
                    "name", displayName(e.clientName()),
                    "bookingId", bookingId,
                    "eventTitle", orDefault(e.eventTitle(), "votre événement"),
                    "reason", orDefault(e.reason(), ""),
                    "eventUrl", eventUrl(e.eventId())));
            emailSender.send(e.clientEmail(), "Échec du paiement – commande n° " + bookingId, html);
        });
    }

    public void sendRefund(PaymentFailedEvent e) {
        once(NotificationType.REFUND, e.bookingId(), e.clientEmail(), bookingId -> {
            String html = render("email/refund", Map.of(
                    "name", displayName(e.clientName()),
                    "bookingId", bookingId,
                    "eventTitle", orDefault(e.eventTitle(), "votre événement"),
                    "amount", e.amount() == null ? "" : e.amount(),
                    "currency", orDefault(e.currency(), "MAD"),
                    "reason", orDefault(e.reason(), "")));
            emailSender.send(e.clientEmail(), "Remboursement – commande n° " + bookingId, html);
        });
    }

    public boolean isRefunded(Long bookingId) {
        return bookingId != null && processed.alreadyProcessed(NotificationType.REFUND, bookingId);
    }

    public void sendExpiration(HoldExpiredEvent e) {
        once(NotificationType.EXPIRATION, e.bookingId(), e.clientEmail(), bookingId -> {
            String html = render("email/expired", Map.of(
                    "name", displayName(e.clientName()),
                    "bookingId", bookingId,
                    "eventTitle", orDefault(e.eventTitle(), "votre événement"),
                    "seats", e.seats() == null ? List.of() : e.seats(),
                    "eventUrl", eventUrl(e.eventId())));
            emailSender.send(e.clientEmail(), "Réservation expirée – commande n° " + bookingId, html);
        });
    }

    public void sendReminder(Reminder e) {
        once(NotificationType.REMINDER, e.bookingId(), e.clientEmail(), bookingId -> {
            String html = render("email/reminder", Map.of(
                    "name", displayName(e.clientName()),
                    "eventTitle", orDefault(e.eventTitle(), "votre événement"),
                    "eventDate", formatDate(e.eventDate()),
                    "venue", orDefault(e.venue(), ""),
                    "ticketsUrl", bookingUrl(bookingId)));
            emailSender.send(e.clientEmail(), "Rappel : " + orDefault(e.eventTitle(), "votre événement") + " approche",
                    html);
        });
    }

    /**
     * Envoie au plus une fois par (type, commande). Un message incomplet est ignoré
     * (le réessayer ne le rendrait pas valide). Une erreur d'envoi remonte : Kafka réessaie,
     * et la commande n'est marquée traitée qu'après un envoi réussi.
     */
    private void once(NotificationType type, Long bookingId, String email, Consumer<Long> send) {
        if (bookingId == null || email == null || email.isBlank()) {
            log.warn("Message {} ignoré : bookingId ou clientEmail manquant (bookingId={})", type, bookingId);
            return;
        }
        if (processed.alreadyProcessed(type, bookingId)) {
            log.info("Message {} déjà traité pour la commande {} : ignoré", type, bookingId);
            return;
        }
        send.accept(bookingId);
        processed.markProcessed(type, bookingId);
    }

    private static List<TicketInfo> ticketsOf(PaymentSucceededEvent e) {
        if (e.tickets() != null && !e.tickets().isEmpty()) {
            List<TicketInfo> out = new ArrayList<>();
            for (int i = 0; i < e.tickets().size(); i++) {
                TicketInfo t = e.tickets().get(i);
                String id = t.ticketId() == null || t.ticketId().isBlank() ? e.bookingId() + "-" + (i + 1) : t.ticketId();
                out.add(new TicketInfo(id, t.seat(), t.category(), t.price()));
            }
            return out;
        }
        int quantity = e.quantity() == null || e.quantity() < 1 ? 1 : e.quantity();
        List<TicketInfo> out = new ArrayList<>();
        for (int i = 1; i <= quantity; i++) {
            out.add(new TicketInfo(e.bookingId() + "-" + i, null, null, null));
        }
        return out;
    }

    private String render(String template, Map<String, Object> variables) {
        Context context = new Context(Locale.FRENCH);
        context.setVariables(variables);
        return templates.process(template, context);
    }

    private String eventUrl(Long eventId) {
        return eventId == null ? props.frontendUrl() : props.frontendUrl() + "/events/" + eventId;
    }

    private String bookingUrl(Long bookingId) {
        return props.frontendUrl() + "/bookings/" + bookingId;
    }

    private static String formatDate(LocalDateTime date) {
        return date == null ? "" : DATE_FORMAT.format(date);
    }

    private static String displayName(String name) {
        return name == null || name.isBlank() ? "Bonjour" : "Bonjour " + name;
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
