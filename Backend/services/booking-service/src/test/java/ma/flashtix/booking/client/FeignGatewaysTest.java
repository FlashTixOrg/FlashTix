package ma.flashtix.booking.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import ma.flashtix.booking.client.PaymentGateway.PaymentRequest;
import ma.flashtix.booking.domain.PaymentOutcome;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;

/**
 * Vrais appels HTTP vers un faux serveur qui joue Keycloak et les trois services, avec la vraie
 * configuration Resilience4j et OpenFeign de config-repo.
 */
@SpringBootTest(properties = {
        "spring.config.import=file:../../config-repo/application.yml,file:../../config-repo/booking-service.yml",
        "spring.datasource.url=jdbc:h2:mem:feign", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
        "eureka.client.enabled=false", "spring.kafka.listener.auto-startup=false", "booking.expiry-interval=PT1H", "booking.refund-interval=PT1H",
        "spring.cloud.openfeign.client.config.default.read-timeout=500",
        "resilience4j.retry.instances.payment.waitDuration=10ms"
})
class FeignGatewaysTest {

    record Call(String method, String uri, String authorization, String body) {
    }

    record Reply(int status, String body, long delayMs) {
    }

    private static final List<Call> CALLS = new CopyOnWriteArrayList<>();
    private static final Deque<Reply> REPLIES = new ArrayDeque<>();
    private static final HttpServer SERVER = start();

    @Autowired WaitingRoomGateway waitingRoom;
    @Autowired InventoryGateway inventory;
    @Autowired PaymentGateway payment;
    @Autowired CircuitBreakerRegistry circuits;
    @Autowired ObjectMapper json;
    @MockBean JwtDecoder jwtDecoder;

    @DynamicPropertySource
    static void addresses(DynamicPropertyRegistry properties) {
        String url = "http://localhost:" + SERVER.getAddress().getPort();
        properties.add("spring.security.oauth2.client.provider.keycloak.token-uri", () -> url + "/token");
        for (String service : List.of("waiting-room-service", "inventory-service", "payment-service")) {
            properties.add("spring.cloud.discovery.client.simple.instances." + service + "[0].uri", () -> url);
        }
    }

    @BeforeEach
    void setUp() {
        CALLS.clear();
        synchronized (REPLIES) {
            REPLIES.clear();
        }
        circuits.circuitBreaker("payment").reset();
        Jwt jwt = Jwt.withTokenValue("jeton-de-sara").header("alg", "none").subject("sara").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @AfterAll
    static void stop() {
        SERVER.stop(0);
    }

    @Test
    void waitingRoomReceivesTheClientToken() {
        reply(200, "{\"valid\":true,\"eventId\":7,\"clientId\":\"sara\",\"reason\":null}");
        reply(200, "{\"valid\":false,\"reason\":\"TOKEN_FOR_ANOTHER_CLIENT\"}");
        assertThat(waitingRoom.isAdmitted("t-1", 7L)).isTrue();
        assertThat(waitingRoom.isAdmitted("t-2", 7L)).isFalse();
        assertThat(CALLS.get(0)).isEqualTo(
                new Call("GET", "/api/queue/tokens/t-1/validate?eventId=7", "Bearer jeton-de-sara", ""));

        assertThat(waitingRoom.isAdmitted(" ", 7L)).isFalse();
        assertThat(CALLS).hasSize(2);
        reply(500, "");
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, () -> waitingRoom.isAdmitted("t-1", 7L));
    }

    @Test
    void endingTheTurnNeverFailsTheBooking() {
        reply(204, "");
        waitingRoom.endTurn(7L);
        assertThat(CALLS).containsExactly(new Call("DELETE", "/api/queue/7", "Bearer jeton-de-sara", ""));

        reply(500, "");
        assertThatCode(() -> waitingRoom.endTurn(7L)).doesNotThrowAnyException();
    }

    @Test
    void inventoryReceivesTheServiceToken() throws Exception {
        reply(204, "");
        assertThat(inventory.hold(101L, 7L, 2, List.of("A12", "A13"), "FOSSE")).isTrue();
        Call hold = CALLS.get(0);
        assertThat(hold.method() + " " + hold.uri()).isEqualTo("PUT /internal/inventory/holds/101");
        assertThat(hold.authorization()).isEqualTo("Bearer jeton-de-service");
        assertThat(json.readTree(hold.body()))
                .isEqualTo(json.readTree("{\"eventId\":7,\"quantity\":2,\"seats\":[\"A12\",\"A13\"],\"category\":\"FOSSE\"}"));

        reply(409, "");
        assertThat(inventory.hold(101L, 7L, 1, List.of(), null)).isFalse();
        reply(400, "");
        assertStatus(HttpStatus.BAD_REQUEST, () -> inventory.hold(101L, 7L, 1, List.of(), null));
        reply(503, "");
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, () -> inventory.hold(101L, 7L, 1, List.of(), null));

        reply(204, "");
        assertThat(inventory.keepForPayment(101L)).isTrue();
        Call keep = CALLS.get(CALLS.size() - 1);
        assertThat(keep.method() + " " + keep.uri()).isEqualTo("PUT /internal/inventory/holds/101/payment");
        reply(409, "");
        assertThat(inventory.keepForPayment(101L)).isFalse();
        reply(500, "");
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, () -> inventory.keepForPayment(101L));

        reply(204, "");
        inventory.release(101L);
        Call release = CALLS.get(CALLS.size() - 1);
        assertThat(release.method() + " " + release.uri()).isEqualTo("DELETE /internal/inventory/holds/101");
    }

    @Test
    void paymentIsRetriedWithTheSameKeyAfterAFailureOrATimeout() throws Exception {
        reply(500, "");
        reply(200, "{\"paymentId\":1,\"outcome\":\"ACCEPTED\",\"status\":\"SUCCEEDED\"}");
        assertThat(payment.pay(request())).isEqualTo(PaymentOutcome.ACCEPTED);
        synchronized (REPLIES) {
            REPLIES.add(new Reply(200, "{}", 900));
        }
        reply(200, "{\"paymentId\":1,\"outcome\":\"REFUSED\"}");
        assertThat(payment.pay(request())).isEqualTo(PaymentOutcome.REFUSED);

        assertThat(CALLS).hasSize(4);
        for (Call call : CALLS) {
            JsonNode body = json.readTree(call.body());
            assertThat(call.uri()).isEqualTo("/internal/payments");
            assertThat(call.authorization()).isEqualTo("Bearer jeton-de-service");
            assertThat(body.get("idempotencyKey").asText()).isEqualTo("k1");
            assertThat(body.get("eventDate").asText()).isEqualTo("2030-06-20T20:00:00");
            assertThat(body.get("amount").decimalValue()).isEqualByComparingTo("300");
        }
    }

    @Test
    void circuitOpensAndStopsCallingPayment() {
        for (int i = 0; i < 6; i++) {
            reply(500, "");
        }
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> payment.pay(request())).isInstanceOf(RuntimeException.class);
        }
        assertThat(circuits.circuitBreaker("payment").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        int before = CALLS.size();
        assertThatThrownBy(() -> payment.pay(request())).isInstanceOf(CallNotPermittedException.class);
        assertThat(CALLS).hasSize(before);
    }

    @Test
    void rejectedRequestIsNeitherRetriedNorCountedAsAnOutage() {
        for (int i = 0; i < 6; i++) {
            reply(409, "");
            assertThatThrownBy(() -> payment.pay(request())).isInstanceOf(RuntimeException.class);
        }
        assertThat(CALLS).hasSize(6);
        assertThat(circuits.circuitBreaker("payment").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    private static PaymentRequest request() {
        return new PaymentRequest("k1", 101L, "sara", "sara@test.com", "Sara", 7L, "Concert",
                LocalDateTime.of(2030, 6, 20, 20, 0), "Tanger", 2, List.of(), "Fosse", new BigDecimal("300.00"), false);
    }

    private static void assertStatus(HttpStatus expected, Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(expected));
    }

    private static void reply(int status, String body) {
        synchronized (REPLIES) {
            REPLIES.add(new Reply(status, body, 0));
        }
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.setExecutor(Executors.newCachedThreadPool(task -> {
                Thread thread = new Thread(task);
                thread.setDaemon(true);
                return thread;
            }));
            server.createContext("/token", exchange -> send(exchange, new Reply(200,
                    "{\"access_token\":\"jeton-de-service\",\"token_type\":\"Bearer\",\"expires_in\":300}", 0)));
            server.createContext("/", exchange -> {
                CALLS.add(new Call(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                Reply reply;
                synchronized (REPLIES) {
                    reply = REPLIES.remove();
                }
                send(exchange, reply);
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void send(HttpExchange exchange, Reply reply) throws IOException {
        try (exchange) {
            Thread.sleep(reply.delayMs());
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void refundCallsPaymentAndReportsFailures() {
        reply(200, "{\"paymentId\":1,\"outcome\":\"ACCEPTED\",\"status\":\"REFUNDED\"}");
        payment.refund(101L);
        assertThat(CALLS.get(0)).isEqualTo(new Call("PUT", "/internal/payments/bookings/101/refund",
                "Bearer jeton-de-service", ""));
        reply(503, "");
        assertThatThrownBy(() -> payment.refund(101L)).isInstanceOf(RuntimeException.class);
        assertThat(CALLS).hasSize(2);
    }
}
