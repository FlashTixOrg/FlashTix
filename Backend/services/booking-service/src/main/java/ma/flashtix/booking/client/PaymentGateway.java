package ma.flashtix.booking.client;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import ma.flashtix.booking.domain.PaymentOutcome;

/** Ce dont Booking a besoin chez Payment. */
public interface PaymentGateway {

    /**
     * Débite le client. Payment doit renvoyer le résultat du premier appel, sans nouveau débit,
     * quand il reçoit une clé déjà connue (y compris si les deux appels sont simultanés).
     *
     * @throws RuntimeException si Payment ne répond pas : on ignore alors si le débit a eu lieu
     */
    PaymentOutcome pay(PaymentRequest request);

    /**
     * Rembourse une commande payée. Le répéter est sans effet.
     *
     * @throws RuntimeException si le remboursement n'est pas confirmé
     */
    void refund(Long bookingId);

    /**
     * @param category   nom affiché sur le billet, ou null
     * @param resultOnly le délai est passé : Payment renvoie le résultat connu, ou refuse sans débiter
     */
    record PaymentRequest(String idempotencyKey, Long bookingId, String clientId, String clientEmail,
                          String clientName, Long eventId, String eventTitle, LocalDateTime eventDate,
                          String eventCity, int quantity, List<String> seats, String category,
                          BigDecimal amount, boolean resultOnly) {
    }
}
