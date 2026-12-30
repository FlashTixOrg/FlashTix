package ma.flashtix.booking.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import ma.flashtix.booking.client.CatalogClient;
import ma.flashtix.booking.client.InventoryGateway;
import ma.flashtix.booking.client.PaymentGateway;
import ma.flashtix.booking.client.WaitingRoomGateway;
import ma.flashtix.booking.client.feign.TicketQrClient;
import ma.flashtix.booking.config.SecurityConfig;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.domain.BookingStatus;
import ma.flashtix.booking.domain.EventSnapshot;
import ma.flashtix.booking.domain.PaymentOutcome;
import ma.flashtix.booking.service.TicketLimitLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private BookingRepository repository;
    @Autowired private TransactionTemplate transaction;
    @MockBean private CatalogClient catalog;
    @MockBean private WaitingRoomGateway waitingRoom;
    @MockBean private InventoryGateway inventory;
    @MockBean private PaymentGateway payment;
    @MockBean private TicketLimitLock limitLock; // fonction propre à PostgreSQL, absente de H2
    @MockBean private JwtDecoder jwtDecoder;
    @MockBean private TicketQrClient ticketQr;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        when(catalog.getEvent(7L)).thenReturn(Map.of("id", 7, "title", "Concert", "price", 150.5,
                "eventDate", "2030-06-01T18:00:00", "city", "Tanger", "status", "VENTES_OUVERTES"));
        when(waitingRoom.isAdmitted(any(), anyLong())).thenReturn(true);
        when(inventory.hold(anyLong(), anyLong(), anyInt(), any(), any())).thenReturn(true);
    }

    private static RequestPostProcessor user(String sub, String role) {
        return jwt().jwt(j -> j.subject(sub).claim("email", sub + "@test.com")
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(SecurityConfig::keycloakRoles);
    }

    private ResultActions create(String sub, String body) throws Exception {
        return mvc.perform(post("/api/bookings").with(user(sub, "CLIENT"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Booking saved(String clientId, int quantity, LocalDateTime createdAt) {
        return repository.save(new Booking(clientId, clientId + "@test.com", null,
                new EventSnapshot(7L, "Concert", null, "Tanger", BigDecimal.TEN), quantity, List.of(), createdAt));
    }

    @Test
    void createsPendingBookingWithCatalogPriceAndClientFromToken() throws Exception {
        create("sara", """
                {"eventId":7,"quantity":2,"seats":["A12","A13"],"totalAmount":1,"clientId":"ahmed"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(301.0))
                .andExpect(jsonPath("$.eventDate").value("2030-06-01T18:00:00"))
                .andExpect(jsonPath("$.eventCity").value("Tanger"))
                .andExpect(jsonPath("$.ticketUsable").value(false))
                .andExpect(jsonPath("$.seats", hasSize(2)));

        Booking b = repository.findAll().get(0);
        assertThat(b.getClientId()).isEqualTo("sara");
        assertThat(b.getClientEmail()).isEqualTo("sara@test.com");
        verify(inventory).hold(b.getId(), 7L, 2, List.of("A12", "A13"), null);
    }

    @Test
    void requiresTokenAndClientRole() throws Exception {
        mvc.perform(get("/api/bookings/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/bookings/me").with(user("org", "ORGANIZER"))).andExpect(status().isForbidden());
    }

    @Test
    void onlyTheOwnerCanGetAnExistingConfirmedTicketQr() throws Exception {
        Booking booking = saved("sara", 2, LocalDateTime.now());
        String path = "/api/bookings/" + booking.getId() + "/tickets/";
        mvc.perform(get(path + "1/qr").with(user("sara", "CLIENT")))
                .andExpect(status().isConflict());
        booking.confirm();
        repository.save(booking);
        mvc.perform(get(path + "2/qr")).andExpect(status().isUnauthorized());
        mvc.perform(get(path + "2/qr").with(user("ahmed", "CLIENT")))
                .andExpect(status().isNotFound());
        mvc.perform(get(path + "3/qr").with(user("sara", "CLIENT")))
                .andExpect(status().isNotFound());
        verify(ticketQr, never()).ticketQr(anyLong(), anyLong(), anyInt());

        byte[] png = {1, 2, 3};
        when(ticketQr.ticketQr(booking.getId(), 7L, 2)).thenReturn(png);
        mvc.perform(get(path + "2/qr").with(user("sara", "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(png));
    }

    @Test
    void salesCountOnlyConfirmedBookingsForTheRequestedEvent() {
        Booking confirmed = saved("sara", 2, LocalDateTime.now());
        confirmed.confirm();
        repository.save(confirmed);
        saved("sara", 1, LocalDateTime.now());

        assertThat(repository.salesByEvent(List.of(7L))).singleElement().satisfies(sale -> {
            assertThat(sale.ticketsSold()).isEqualTo(2);
            assertThat(sale.reservations()).isEqualTo(1);
            assertThat(sale.revenue()).isEqualByComparingTo("20.00");
        });
        assertThat(repository.salesByEvent(List.of(8L))).isEmpty();
    }

    @Test
    void refusesInvalidRequests() throws Exception {
        create("sara", "{\"eventId\":7,\"quantity\":5}").andExpect(status().isBadRequest());
        create("sara", "{\"eventId\":7}").andExpect(status().isBadRequest());
        create("sara", "{\"quantity\":1}").andExpect(status().isBadRequest());
        create("sara", "{\"eventId\":7,\"quantity\":2,\"seats\":[\"A12\"]}").andExpect(status().isBadRequest());
        assertThat(repository.count()).isZero();
        verify(inventory, never()).hold(anyLong(), anyLong(), anyInt(), any(), any());
    }

    @Test
    void refusesAccountWithoutEmail() throws Exception {
        mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":7,\"quantity\":1}")
                        .with(jwt().jwt(j -> j.subject("x").claim("realm_access", Map.of("roles", List.of("CLIENT"))))
                                .authorities(SecurityConfig::keycloakRoles)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void limitsToFourTicketsPerClientAndEvent() throws Exception {
        saved("sara", 3, LocalDateTime.now());
        saved("ahmed", 4, LocalDateTime.now());

        create("sara", "{\"eventId\":7,\"quantity\":2}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Maximum 4 billets par client et par événement"));
        create("sara", "{\"eventId\":7,\"quantity\":1}").andExpect(status().isCreated());
    }

    @Test
    void cancelledAndOverdueBookingsDoNotCountInTheLimit() throws Exception {
        saved("sara", 4, LocalDateTime.now().minusMinutes(6));
        Booking cancelled = saved("sara", 4, LocalDateTime.now());
        cancelled.cancel();
        repository.save(cancelled);

        create("sara", "{\"eventId\":7,\"quantity\":4}").andExpect(status().isCreated());
    }

    @Test
    void paidBookingWaitingForConfirmationStillCountsInTheLimit() throws Exception {
        Booking paid = saved("sara", 4, LocalDateTime.now().minusMinutes(6));
        recordPayment(paid);
        create("sara", "{\"eventId\":7,\"quantity\":1}").andExpect(status().isConflict());
    }

    @Test
    void refusesFinishedEventsButAcceptsUnknownOrUnreadableDates() throws Exception {
        when(catalog.getEvent(9L)).thenReturn(Map.of("title", "Match", "price", 100,
                "eventDate", LocalDateTime.now().minusHours(5).toString()));
        create("sara", "{\"eventId\":9,\"quantity\":1}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Cet événement est terminé"));
        verify(inventory, never()).hold(anyLong(), anyLong(), anyInt(), any(), any());

        when(catalog.getEvent(9L)).thenReturn(Map.of("title", "Match", "price", 100, "status", "VENTES_OUVERTES"));
        create("sara", "{\"eventId\":9,\"quantity\":1}").andExpect(status().isCreated());
        when(catalog.getEvent(9L)).thenReturn(Map.of("title", "Match", "price", 100,
                "status", "VENTES_OUVERTES", "eventDate", "bientôt"));
        create("sara", "{\"eventId\":9,\"quantity\":1}").andExpect(status().isCreated());
    }

    @Test
    void ticketStaysUsableUntilFourHoursAfterTheStart() throws Exception {
        for (var hours : Map.of(3, true, 5, false).entrySet()) {
            Booking b = new Booking("sara", "sara@test.com", null, new EventSnapshot(7L, "Match",
                    LocalDateTime.now().minusHours(hours.getKey()), "Tanger", BigDecimal.TEN), 1, List.of(),
                    LocalDateTime.now().minusDays(1));
            b.confirm();
            mvc.perform(get("/api/bookings/" + repository.save(b).getId()).with(user("sara", "CLIENT")))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.ticketUsable").value(hours.getValue()));
        }
    }

    private void recordPayment(Booking b) {
        b.startPayment("k-" + b.getId());
        repository.save(b);
        transaction.executeWithoutResult(tx -> repository.recordPayment(b.getId(), PaymentOutcome.ACCEPTED));
    }

    @Test
    void savesNothingWhenSeatIsTakenTokenIsRefusedOrCatalogIsDown() throws Exception {
        when(inventory.hold(anyLong(), anyLong(), anyInt(), any(), any())).thenReturn(false);
        create("sara", "{\"eventId\":7,\"quantity\":1,\"seats\":[\"A12\"]}").andExpect(status().isConflict());

        when(waitingRoom.isAdmitted(eq("bad"), anyLong())).thenReturn(false);
        create("sara", "{\"eventId\":7,\"quantity\":1,\"entryToken\":\"bad\"}").andExpect(status().isForbidden());

        when(catalog.getEvent(8L)).thenReturn(Map.of("error", "indisponible", "id", 8));
        create("sara", "{\"eventId\":8,\"quantity\":1}").andExpect(status().isServiceUnavailable());

        assertThat(repository.count()).isZero();
        verify(inventory, never()).release(any());
    }

    @Test
    void clientsOnlySeeAndCancelTheirOwnBookings() throws Exception {
        Booking sara = saved("sara", 1, LocalDateTime.now());

        mvc.perform(get("/api/bookings/me").with(user("sara", "CLIENT"))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/bookings/" + sara.getId()).with(user("sara", "CLIENT"))).andExpect(status().isOk());

        mvc.perform(get("/api/bookings/me").with(user("ahmed", "CLIENT"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/bookings/" + sara.getId()).with(user("ahmed", "CLIENT")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/bookings/" + sara.getId() + "/cancel").with(user("ahmed", "CLIENT")))
                .andExpect(status().isNotFound());
        assertThat(repository.findById(sara.getId()).orElseThrow().getStatus()).isEqualTo(BookingStatus.PENDING);
        verify(inventory, never()).release(any());
    }

    @Test
    void cancelsOnlyUnpaidBookingsAndReleasesSeats() throws Exception {
        Booking pending = saved("sara", 1, LocalDateTime.now());
        mvc.perform(post("/api/bookings/" + pending.getId() + "/cancel").with(user("sara", "CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(inventory).release(pending.getId());

        Booking paid = saved("sara", 1, LocalDateTime.now());
        paid.confirm();
        paid = repository.save(paid);
        mvc.perform(post("/api/bookings/" + paid.getId() + "/cancel").with(user("sara", "CLIENT")))
                .andExpect(status().isConflict());
        verify(inventory, never()).release(paid.getId());
    }

    @Test
    void waitingRoomIsOnlyRequiredForFlashSales() throws Exception {
        when(waitingRoom.isAdmitted(any(), anyLong())).thenReturn(false);
        for (boolean flash : new boolean[] {true, false}) {
            when(catalog.getEvent(7L)).thenReturn(Map.of("id", 7, "title", "Concert", "price", 150.5,
                    "status", "VENTES_OUVERTES", "flashSale", flash));
            create("sara", "{\"eventId\":7,\"quantity\":1}")
                    .andExpect(flash ? status().isForbidden() : status().isCreated());
        }
    }

    @Test
    void aBookingEndsTheTurnButARefusalKeepsIt() throws Exception {
        String body = "{\"eventId\":7,\"quantity\":1,\"entryToken\":\"ok\"}";
        when(catalog.getEvent(7L)).thenReturn(Map.of("id", 7, "title", "Concert", "price", 150.5,
                "status", "VENTES_OUVERTES", "flashSale", true));
        when(inventory.hold(anyLong(), anyLong(), anyInt(), any(), any())).thenReturn(false);
        create("sara", body).andExpect(status().isConflict());
        verify(waitingRoom, never()).endTurn(any());

        when(inventory.hold(anyLong(), anyLong(), anyInt(), any(), any())).thenReturn(true);
        create("sara", body).andExpect(status().isCreated());
        verify(waitingRoom).endTurn(7L);

        when(catalog.getEvent(8L)).thenReturn(Map.of("id", 8, "title", "Match", "price", 60,
                "status", "VENTES_OUVERTES", "flashSale", false));
        create("sara", "{\"eventId\":8,\"quantity\":1}").andExpect(status().isCreated());
        verify(waitingRoom, never()).endTurn(8L);
    }

    @Test
    void bookingIsRefusedUntilSalesOpen() throws Exception {
        String body = "{\"eventId\":7,\"quantity\":1}";
        when(catalog.getEvent(7L)).thenReturn(Map.of("id", 7, "title", "Concert", "price", 150.5));
        create("sara", body).andExpect(status().isConflict());
        when(catalog.getEvent(7L)).thenReturn(Map.of("id", 7, "title", "Concert", "price", 150.5, "status", "PUBLIE"));
        create("sara", body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Les ventes ne sont pas ouvertes"));
        verify(waitingRoom, never()).isAdmitted(any(), anyLong());
        verify(inventory, never()).hold(anyLong(), anyLong(), anyInt(), any(), any());
        assertThat(repository.count()).isZero();

        // Complet selon Catalog : Inventory décide, une place vient peut-être d'être libérée
        when(catalog.getEvent(7L)).thenReturn(Map.of("id", 7, "title", "Concert", "price", 150.5, "status", "COMPLET"));
        create("sara", body).andExpect(status().isCreated());
        when(inventory.hold(anyLong(), anyLong(), anyInt(), any(), any())).thenReturn(false);
        create("ali", body).andExpect(status().isConflict());
    }

    private static Map<String, Object> ticket(String code, String name, Object price) {
        return Map.of("code", code, "name", name, "price", price, "capacity", 100);
    }

    private void eventWith(List<Map<String, Object>> tickets) {
        when(catalog.getEvent(7L)).thenReturn(Map.of("id", 7, "title", "Concert", "status", "VENTES_OUVERTES",
                "ticketCategories", tickets)); // pas de "price" : les catégories ont des prix différents
    }

    @Test
    void chosenCategorySetsThePriceAndTheSeatsToHold() throws Exception {
        eventWith(List.of(ticket("FOSSE", "Fosse", 150.5), ticket("VIP", "Carré VIP", 600)));
        create("sara", "{\"eventId\":7,\"quantity\":2,\"category\":\"VIP\",\"totalAmount\":1}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(1200))
                .andExpect(jsonPath("$.category").value("VIP"))
                .andExpect(jsonPath("$.categoryName").value("Carré VIP"));
        verify(inventory).hold(repository.findAll().get(0).getId(), 7L, 2, List.of(), "VIP");
    }

    @Test
    void categoryIsRequiredOnlyWhenThereIsAChoice() throws Exception {
        eventWith(List.of(ticket("FOSSE", "Fosse", 150), ticket("VIP", "Carré VIP", 600)));
        create("sara", "{\"eventId\":7,\"quantity\":1}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Choisissez une catégorie de billets"));
        create("sara", "{\"eventId\":7,\"quantity\":1,\"category\":\"LOGE\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Catégorie de billets inconnue"));
        assertThat(repository.count()).isZero();

        eventWith(List.of(ticket("GA", "Unique", 100)));
        create("sara", "{\"eventId\":7,\"quantity\":1}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.category").value("GA"));
    }
}
