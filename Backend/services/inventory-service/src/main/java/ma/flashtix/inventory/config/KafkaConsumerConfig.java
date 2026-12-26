package ma.flashtix.inventory.config;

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

    // Une panne temporaire de Redis ou PostgreSQL ne doit pas perdre un paiement.
    @Bean
    public DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
