package ma.flashtix.notification.service;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import ma.flashtix.notification.config.NotificationProperties;
import org.springframework.stereotype.Component;

/**
 * Contenu signé des QR codes : {@code FTX1.<ticketId>.<bookingId>.<eventId>.<signature>}.
 * La signature (HMAC-SHA256, base64url) empêche de fabriquer un billet valide à la main ;
 * le contrôle à l'entrée vérifie la signature avec la même clé.
 */
@Component
public class TicketSigner {

    private static final String PREFIX = "FTX1";
    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public TicketSigner(NotificationProperties props) {
        this.key = new SecretKeySpec(props.ticketSecret().getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String sign(String ticketId, long bookingId, Long eventId) {
        String payload = String.join(".", PREFIX, ticketId, Long.toString(bookingId),
                eventId == null ? "0" : eventId.toString());
        return payload + "." + hmac(payload);
    }

    public boolean verify(String qrContent) {
        int lastDot = qrContent.lastIndexOf('.');
        if (lastDot <= 0 || !qrContent.startsWith(PREFIX + ".")) {
            return false;
        }
        String payload = qrContent.substring(0, lastDot);
        byte[] expected = hmac(payload).getBytes(StandardCharsets.US_ASCII);
        byte[] actual = qrContent.substring(lastDot + 1).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual);
    }

    private String hmac(String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] sig = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }
}
