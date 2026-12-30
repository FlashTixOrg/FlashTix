package ma.flashtix.notification.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.util.List;
import ma.flashtix.notification.config.NotificationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Envoi SMTP d'un email HTML, avec images intégrées (QR codes) référencées par cid et pièces jointes PDF. */
@Component
public class EmailSender {

    private static final Logger log = LoggerFactory.getLogger(EmailSender.class);

    /** Image intégrée à l'email : {@code <img src="cid:contentId">}. */
    public record InlineImage(String contentId, byte[] png) {
    }

    /** Fichier PDF joint à l'email. */
    public record Attachment(String fileName, byte[] pdf) {
    }

    private final JavaMailSender mailSender;
    private final NotificationProperties props;

    public EmailSender(JavaMailSender mailSender, NotificationProperties props) {
        this.mailSender = mailSender;
        this.props = props;
    }

    public void send(String to, String subject, String html) {
        send(to, subject, html, List.of(), List.of());
    }

    public void send(String to, String subject, String html, List<InlineImage> images,
                     List<Attachment> attachments) {
        if (!props.mailEnabled()) {
            log.info("[email désactivé] à={} objet=\"{}\" ({} image(s), {} pièce(s) jointe(s))", to, subject,
                    images.size(), attachments.size());
            return;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message,
                    !images.isEmpty() || !attachments.isEmpty(), "UTF-8");
            helper.setFrom(props.from());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
            for (InlineImage image : images) {
                helper.addInline(image.contentId(), new ByteArrayResource(image.png()), "image/png");
            }
            for (Attachment attachment : attachments) {
                helper.addAttachment(attachment.fileName(), new ByteArrayResource(attachment.pdf()), "application/pdf");
            }
            mailSender.send(message);
            log.info("Email envoyé à {} : \"{}\"", to, subject);
        } catch (MessagingException e) {
            throw new IllegalStateException("Construction de l'email impossible", e);
        }
    }
}
