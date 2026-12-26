package ma.flashtix.notification.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réglages du service (préfixe {@code notification}).
 *
 * @param mailEnabled     false : les emails sont seulement journalisés (pas de SMTP nécessaire)
 * @param from            adresse d'expédition
 * @param ticketSecret    clé HMAC qui signe le contenu des QR codes (à changer en production)
 * @param frontendUrl     adresse du front, pour les liens « Mes billets »
 * @param dedupCacheSize  nombre d'événements Kafka déjà traités gardés en mémoire (idempotence)
 * @param reminderBefore  délai entre l'email de rappel et le début de l'événement
 */
@ConfigurationProperties(prefix = "notification")
public record NotificationProperties(
        @DefaultValue("true") boolean mailEnabled,
        @DefaultValue("FlashTix <no-reply@flashtix.ma>") String from,
        @DefaultValue("change-me-flashtix-ticket-secret") String ticketSecret,
        @DefaultValue("http://localhost:4200") String frontendUrl,
        @DefaultValue("10000") int dedupCacheSize,
        @DefaultValue("24h") Duration reminderBefore) {
}
