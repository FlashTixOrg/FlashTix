package ma.flashtix.booking.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.JsonMessageConverter;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Lecture des événements Kafka.
 *
 * Les producteurs n'envoient pas d'en-tête de type : la valeur arrive en texte JSON
 * (StringDeserializer) et le JsonMessageConverter la convertit dans le type du
 * paramètre de chaque méthode @KafkaListener.
 *
 * Spring Boot branche ces deux beans tout seul dans la factory de listeners
 * auto-configurée (KafkaAnnotationDrivenConfiguration).
 */
@Configuration
public class KafkaConsumerConfig {

    @Bean
    public JsonMessageConverter jsonMessageConverter() {
        return new JsonMessageConverter();
    }

    /**
     * Nouvel essai chaque seconde, sans limite, comme Inventory : une panne temporaire de
     * PostgreSQL ne doit pas perdre un résultat de paiement.
     * Un JSON invalide n'est pas réessayé : les erreurs de conversion sont fatales
     * par défaut dans DefaultErrorHandler.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
