package ma.flashtix.catalog.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Map;
import ma.flashtix.catalog.client.InventoryClient.StockCategory;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Routes et JSON décrits dans les README d'Inventory et de Payment. */
class ServiceClientsTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    @Test
    void createsStock() {
        server.expect(requestTo("http://inventory-service/internal/inventory/events/7/stock"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("{\"categories\":[{\"code\":\"VIP\",\"capacity\":2}]}", true))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));
        new InventoryClient(builder).createStock(7L, List.of(new StockCategory("VIP", 2)));
        server.verify();
    }

    @Test
    void sendsNumberedSeatsInTheStockPlan() {
        server.expect(requestTo("http://inventory-service/internal/inventory/events/7/stock"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("""
                        {"categories":[{"code":"VIP","capacity":2,"seats":["A1","A2"]}]}
                        """, true))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));
        new InventoryClient(builder).createStock(7L, List.of(new StockCategory("VIP", 2, List.of("A1", "A2"))));
        server.verify();
    }

    @Test
    void readsAvailability() {
        server.expect(requestTo("http://inventory-service/internal/inventory/events/7/availability"))
                .andRespond(withSuccess("""
                        {"eventId":7,"available":3,"categories":[{"code":"FOSSE","capacity":3,"available":3},
                         {"code":"VIP","capacity":2,"available":0}]}""", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://inventory-service/internal/inventory/events/8/availability"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        InventoryClient inventory = new InventoryClient(builder);
        assertThat(inventory.availability(7L)).contains(Map.of("FOSSE", 3L, "VIP", 0L));
        assertThat(inventory.availability(8L)).isEmpty();
    }

    @Test
    void cancelsEventInPayment() {
        server.expect(requestTo("http://payment-service/internal/payments/events/7/cancellation"))
                .andExpect(method(HttpMethod.PUT)).andRespond(withStatus(HttpStatus.NO_CONTENT));
        new PaymentClient(builder).cancelEvent(7L);
        server.verify();
    }

    @Test
    void cancelsEventInBooking() {
        server.expect(requestTo("http://booking-service/internal/bookings/events/7/cancellation"))
                .andExpect(method(HttpMethod.PUT)).andRespond(withStatus(HttpStatus.NO_CONTENT));
        new BookingClient(builder).cancelEvent(7L);
        server.verify();
    }
}
