package ma.flashtix.inventory;

import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false", "eureka.client.enabled=false",
        "spring.kafka.listener.auto-startup=false", "inventory.expiration.enabled=false",
        "spring.datasource.url=${INVENTORY_TEST_JDBC_URL}", "spring.jpa.hibernate.ddl-auto=update"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_JDBC_URL", matches = ".+")
class InventoryHoldTest {
    @Autowired MockMvc api;
    @Autowired JdbcTemplate db;
    @Autowired StringRedisTemplate redis;
    private final long event = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE / 4);
    private final long first = event * 2;
    private final long second = first + 1;

    @BeforeEach
    void stock() {
        for (String seat : List.of("A12", "A13")) {
            db.update("insert into seats(event_id, seat_number, status) values (?, ?, 'DISPONIBLE')", event, seat);
        }
    }

    private int hold(long booking, int quantity, String seats) throws Exception {
        return api.perform(put("/internal/inventory/holds/{id}", booking)
                .with(jwt().jwt(j -> j.claim("azp", "booking-service")))
                .contentType("application/json").content("""
                        {"eventId":%d,"quantity":%d,"seats":%s}
                        """.formatted(event, quantity, seats))).andReturn().getResponse().getStatus();
    }

    private int release(long booking) throws Exception {
        return api.perform(delete("/internal/inventory/holds/{id}", booking)
                .with(jwt().jwt(j -> j.claim("azp", "booking-service"))))
                .andReturn().getResponse().getStatus();
    }

    private String key(String seat) { return "inventory:{" + event + "}:seat:" + seat; }

    @Test
    void simultaneousOrdersHaveOneWinner() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(16);
        try {
            var results = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 200; i++) {
                long booking = first + i;
                results.add(pool.submit(() -> {
                    start.await();
                    return hold(booking, 1, "[\"A12\"]");
                }));
            }
            start.countDown();
            var statuses = new ArrayList<Integer>();
            for (var result : results) statuses.add(result.get(30, java.util.concurrent.TimeUnit.SECONDS));
            assertThat(statuses).filteredOn(status -> status == 204).hasSize(1);
            assertThat(statuses).filteredOn(status -> status == 409).hasSize(199);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void numberedAndGeneralAdmissionShareStockAndRequestsAreAtomic() throws Exception {
        assertThat(hold(first, 1, "[\"A12\"]")).isEqualTo(204);
        assertThat(hold(second, 2, "[\"A12\",\"A13\"]")).isEqualTo(409);
        assertThat(hold(second, 2, "[]")).isEqualTo(409);
        assertThat(hold(second, 1, "[]")).isEqualTo(204);
        assertThat(redis.opsForValue().get(key("A13"))).isEqualTo(Long.toString(second));
    }

    @Test
    void replayDoesNotExtendHoldAndReleaseIsIdempotent() throws Exception {
        assertThat(hold(first, 2, "[]")).isEqualTo(204);
        var ttl = redis.getExpire(key("A12"), java.util.concurrent.TimeUnit.MILLISECONDS);
        assertThat(ttl).isBetween(290000L, 300000L);
        assertThat(hold(first, 2, "[]")).isEqualTo(204);
        assertThat(redis.getExpire(key("A12"), java.util.concurrent.TimeUnit.MILLISECONDS)).isLessThanOrEqualTo(ttl);
        assertThat(hold(first, 1, "[]")).isEqualTo(409);
        assertThat(release(first)).isEqualTo(204);
        assertThat(hold(second, 2, "[]")).isEqualTo(204);
        assertThat(release(first)).isEqualTo(204);
        assertThat(redis.opsForValue().get(key("A12"))).isEqualTo(Long.toString(second));
    }

    @Test
    void expiredSeatsCanBeReassignedAndLateReleaseIsHarmless() throws Exception {
        assertThat(hold(first, 2, "[]")).isEqualTo(204);
        db.update("update inventory_holds set expires_at = now() - interval '1 second' where booking_id=?", first);
        redis.delete(List.of(key("A12"), key("A13")));
        assertThat(hold(first, 2, "[]")).isEqualTo(409);
        assertThat(hold(second, 2, "[]")).isEqualTo(204);
        assertThat(release(first)).isEqualTo(204);
        assertThat(redis.opsForValue().get(key("A12"))).isEqualTo(Long.toString(second));
    }

    private int keepForPayment(long booking) throws Exception {
        return api.perform(put("/internal/inventory/holds/{id}/payment", booking)
                .with(jwt().jwt(j -> j.claim("azp", "booking-service"))))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void seatsStayHeldWhilePaymentIsPending() throws Exception {
        assertThat(hold(first, 2, "[]")).isEqualTo(204);
        assertThat(keepForPayment(first)).isEqualTo(204);
        assertThat(keepForPayment(first)).isEqualTo(204);
        assertThat(db.queryForObject("select expires_at > now() + interval '23 hours' from inventory_holds where booking_id=?",
                Boolean.class, first)).isTrue();
        assertThat(redis.getExpire(key("A12"), java.util.concurrent.TimeUnit.HOURS)).isGreaterThanOrEqualTo(23);
        assertThat(hold(second, 1, "[]")).isEqualTo(409);
        assertThat(release(first)).isEqualTo(204);
        assertThat(keepForPayment(first)).isEqualTo(409);
        assertThat(hold(second, 1, "[]")).isEqualTo(204);
    }

    @Test
    void paymentCannotStartOnceSeatsAreLostButMayBeRepeatedAfterTheSale() throws Exception {
        assertThat(keepForPayment(first)).isEqualTo(409);
        assertThat(hold(first, 2, "[]")).isEqualTo(204);
        db.update("update inventory_holds set expires_at = now() - interval '1 second' where booking_id=?", first);
        assertThat(keepForPayment(first)).isEqualTo(409);
        db.update("update inventory_holds set released = true, outcome = 'SOLD' where booking_id=?", first);
        assertThat(keepForPayment(first)).isEqualTo(204);
    }

    @Test
    void rejectsInvalidSoldAndUnknownSeats() throws Exception {
        assertThat(hold(first, 5, "[]")).isEqualTo(400);
        assertThat(hold(first, 2, "[\"A12\",\"A12\"]")).isEqualTo(400);
        assertThat(hold(first, 1, "[\"A99\"]")).isEqualTo(409);
        db.update("update seats set status='VENDUE' where event_id=? and seat_number='A12'", event);
        assertThat(hold(first, 1, "[\"A12\"]")).isEqualTo(409);
        assertThat(hold(first, 2, "[]")).isEqualTo(409);
    }

    @Test
    void internalRouteRequiresBookingIdentity() throws Exception {
        String url = "/internal/inventory/holds/" + first;
        assertThat(api.perform(delete(url)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(api.perform(delete(url).with(jwt().jwt(j -> j.claim("azp", "frontend"))))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }
}
