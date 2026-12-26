package ma.flashtix.inventory;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false", "eureka.client.enabled=false",
        "spring.kafka.listener.auto-startup=false", "inventory.expiration.enabled=false",
        "spring.datasource.url=${INVENTORY_TEST_JDBC_URL}", "spring.jpa.hibernate.ddl-auto=update"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_JDBC_URL", matches = ".+")
class StockTest {
    @Autowired MockMvc api;
    @Autowired JdbcTemplate db;
    private final long event = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE / 4);
    private final String stock = "/internal/inventory/events/" + event + "/stock";
    private static final String PLAN = """
            {"categories":[{"code":"VIP","capacity":2,"seats":["A1","A2"]},{"code":"FOSSE","capacity":3}]}
            """;

    private int send(String uri, String client, String body) throws Exception {
        return api.perform(put(uri).with(jwt().jwt(j -> j.claim("azp", client)))
                .contentType("application/json").content(body)).andReturn().getResponse().getStatus();
    }

    private int publish(String plan) throws Exception {
        return send(stock, "catalog-service", plan);
    }

    private int reserve(long booking, String extra) throws Exception {
        return send("/internal/inventory/holds/" + booking, "booking-service",
                "{\"eventId\":" + event + ",\"quantity\":1" + extra + "}");
    }

    private int count() {
        return db.queryForObject("select count(*) from seats where event_id=?", Integer.class, event);
    }

    @Test
    void countsDistinctAvailableSeatsByCategory() throws Exception {
        String url = "/internal/inventory/events/" + event + "/availability";
        var catalog = jwt().jwt(j -> j.claim("azp", "catalog-service"));
        api.perform(get(url).with(catalog)).andExpect(status().isNotFound());
        assertThat(publish(PLAN)).isEqualTo(204);
        assertThat(reserve(event, ",\"seats\":[\"A1\"]")).isEqualTo(204);
        db.update("update seats set status='VENDUE' where event_id=? and seat_number='A2'", event);
        api.perform(get(url).with(catalog)).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(3))
                .andExpect(jsonPath("$.categories[0].code").value("FOSSE"))
                .andExpect(jsonPath("$.categories[0].available").value(3))
                .andExpect(jsonPath("$.categories[1].capacity").value(2))
                .andExpect(jsonPath("$.categories[1].available").value(0));
        api.perform(get(url).with(jwt().jwt(j -> j.claim("azp", "frontend")))).andExpect(status().isForbidden());
        assertThat(db.queryForList("select is_full from inventory_stock_transitions where event_id=?",
                Boolean.class, event)).containsExactly(false);
    }

    @Test
    void onlyCatalogMayInitialize() throws Exception {
        assertThat(send(stock, "booking-service", PLAN)).isEqualTo(403);
        assertThat(send(stock, "frontend", PLAN)).isEqualTo(403);
        assertThat(publish(PLAN)).isEqualTo(204);
        assertThat(count()).isEqualTo(5);
    }

    @Test
    void concurrentPublicationsProduceOneBookableStock() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> job = () -> { start.await(); return publish("{\"capacity\":3}"); };
            var first = pool.submit(job);
            var second = pool.submit(job);
            start.countDown();
            assertThat(first.get()).isEqualTo(204);
            assertThat(second.get()).isEqualTo(204);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count()).isEqualTo(3);
        assertThat(reserve(event, "")).isEqualTo(204);
        assertThat(publish("{\"capacity\":4}")).isEqualTo(409);
        assertThat(count()).isEqualTo(3);
    }

    @Test
    void adoptsLegacyStockAndPreservesSalesAndHoldsOnReplay() throws Exception {
        db.update("insert into seats(event_id,seat_number,status) values (?, 'A1','VENDUE')", event);
        assertThat(publish(PLAN)).isEqualTo(204);
        assertThat(reserve(event, ",\"seats\":[\"A2\"]")).isEqualTo(204);
        assertThat(publish(PLAN)).isEqualTo(204);
        assertThat(reserve(event+1, ",\"seats\":[\"A2\"]")).isEqualTo(409);
        assertThat(reserve(event+1, ",\"seats\":[\"A1\"]")).isEqualTo(409);
        assertThat(reserve(event+1, "")).isEqualTo(400);
        assertThat(reserve(event+1, ",\"category\":\"VIP\"")).isEqualTo(409);
        assertThat(reserve(event+1, ",\"category\":\"FOSSE\"")).isEqualTo(204);
    }

    @Test
    void invalidSecondCategoryRollsBackFirstBatch() throws Exception {
        assertThat(publish("""
                {"categories":[{"code":"GA","capacity":1000},{"code":"VIP","capacity":2,"seats":["X","X"]}]}
                """)).isEqualTo(400);
        assertThat(count()).isZero();
    }
}
