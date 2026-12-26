package ma.flashtix.catalog;

import java.time.Duration;
import ma.flashtix.catalog.domain.Event;
import ma.flashtix.catalog.domain.EventRepository;
import ma.flashtix.catalog.messaging.StockListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {
        "spring.config.name=catalog-test", "spring.cloud.config.enabled=false", "eureka.client.enabled=false",
        "spring.datasource.url=${CATALOG_TEST_JDBC_URL}", "spring.jpa.hibernate.ddl-auto=update",
        "spring.kafka.bootstrap-servers=${INVENTORY_TEST_KAFKA}", "spring.kafka.consumer.auto-offset-reset=earliest"
})
@EnabledIfEnvironmentVariable(named = "CATALOG_TEST_JDBC_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_KAFKA", matches = ".+")
class StockListenerTest {
    @Autowired EventRepository events;
    @Autowired KafkaTemplate<String,String> kafka;
    @Autowired StockListener listener;

    @Test
    void catalogReflectsKafkaUpdatesAndIgnoresOlderRevisions() throws Exception {
        long id = events.save(new Event()).getId();
        String full = "{\"eventId\":" + id + ",\"revision\":1,\"full\":true}";
        String available = "{\"eventId\":" + id + ",\"revision\":2,\"full\":false}";
        kafka.send("inventory.availability.changed", String.valueOf(id), full).get();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(events.findById(id).orElseThrow().getStockStatus()).isEqualTo("COMPLET"));
        kafka.send("inventory.availability.changed", String.valueOf(id), available).get();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(events.findById(id).orElseThrow().getStockStatus()).isEqualTo("DISPONIBLE"));
        listener.receive(full);
        listener.receive(available);
        assertThat(events.findById(id).orElseThrow().getStockStatus()).isEqualTo("DISPONIBLE");
    }
}
