package ma.flashtix.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import ma.flashtix.payment.domain.PaymentRepository;
import ma.flashtix.payment.service.PaymentService;
import ma.flashtix.payment.web.dto.PaymentRequest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;

/** Le job envoie le résultat tout seul, au format lu par Booking, Inventory et Notification. */
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "payment.jobs-enabled=true",
        "spring.datasource.url=jdbc:h2:mem:payment-kafka"
})
@EmbeddedKafka(partitions = 1, topics = {"payment.succeeded", "payment.failed"})
class PaymentKafkaTest {

    @Autowired PaymentService service;
    @Autowired PaymentRepository payments;
    @Autowired EmbeddedKafkaBroker broker;
    @Autowired ObjectMapper json;

    @Test
    void jobPublishesTheResult() throws Exception {
        service.pay(new PaymentRequest("k-kafka", 501L, "c1", "sara@example.com", "Sara", 7L, "Concert",
                LocalDateTime.of(2030, 6, 20, 20, 0), "Tanger", 1, List.of(), "Carré VIP", new BigDecimal("150.00"), false));

        Map<String, Object> props = KafkaTestUtils.consumerProps("test", "true", broker);
        try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(),
                new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumer, "payment.succeeded");
            ConsumerRecord<String, String> message =
                    KafkaTestUtils.getSingleRecord(consumer, "payment.succeeded", Duration.ofSeconds(20));
            assertThat(message.key()).isEqualTo("501");
            assertThat(message.headers().lastHeader("__TypeId__")).isNull();
            JsonNode body = json.readTree(message.value());
            assertThat(body.get("bookingId").asLong()).isEqualTo(501);
            assertThat(body.get("amount").decimalValue()).isEqualByComparingTo("150");
            assertThat(body.get("tickets")).hasSize(1);
            assertThat(body.get("tickets").get(0).get("category").asText()).isEqualTo("Carré VIP");
        }
    }
}
