package ma.flashtix.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import ma.flashtix.catalog.client.BookingClient;
import ma.flashtix.catalog.client.InventoryClient;
import ma.flashtix.catalog.client.InventoryClient.StockCategory;
import ma.flashtix.catalog.client.PaymentClient;
import ma.flashtix.catalog.config.SecurityConfig;
import ma.flashtix.catalog.domain.EventRepository;
import ma.flashtix.catalog.domain.OrganizerRepository;
import ma.flashtix.catalog.service.EventJobs;
import ma.flashtix.catalog.service.EventSearch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.ResourceAccessException;

@SpringBootTest
@AutoConfigureMockMvc
class CatalogTest {

    private static final RequestPostProcessor OWNER = user("org1", "ORGANIZER");
    private static final RequestPostProcessor OTHER = user("org2", "ORGANIZER");
    private static final RequestPostProcessor ADMIN = user("admin1", "ADMIN");
    private static final RequestPostProcessor CLIENT = user("client1", "CLIENT");
    private static final String REASON = "{\"reason\":\"Photo manquante\"}";
    private static final String TWO_PRICES = """
            [{"code":"VIP","name":"VIP","price":800,"capacity":10},{"code":"PELOUSE","name":"Pelouse","price":150,"capacity":90}]""";

    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired EventRepository events;
    @Autowired OrganizerRepository organizers;
    @Autowired EventJobs jobs;
    @Autowired EventSearch search;
    @Autowired JdbcTemplate db;
    @MockBean InventoryClient inventory;
    @MockBean PaymentClient payment;
    @MockBean BookingClient booking;

    @BeforeEach
    void setUp() throws Exception {
        events.deleteAll();
        organizers.deleteAll();
        search.refresh();
        for (RequestPostProcessor organizer : List.of(OWNER, OTHER)) {
            call(put("/api/organizers/me"), organizer, "{\"companyName\":\"Tanger Live\"}").andExpect(status().isOk());
        }
        call(post("/api/organizers/org1/approve"), ADMIN, null).andExpect(status().isOk());
        call(post("/api/organizers/org2/approve"), ADMIN, null).andExpect(status().isOk());
    }

    @Test
    void coverPhotoIsStoredAndFollowsDraftOwnershipAndVisibility() throws Exception {
        long id = create("Concert avec photo", "Rabat", TWO_PRICES);
        String photoPath = "/api/events/" + id + "/photo";
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB), "png", output);
        byte[] png = output.toByteArray();
        var photo = new MockMultipartFile("photo", "cover.png", "image/png", png);
        var invalid = new MockMultipartFile("photo", "invalid.png", "image/png", new byte[]{1, 2, 3});

        api.perform(multipart(HttpMethod.PUT, photoPath).file(photo).with(OTHER))
                .andExpect(status().isForbidden());
        api.perform(multipart(HttpMethod.PUT, photoPath).file(invalid).with(OWNER))
                .andExpect(status().isUnsupportedMediaType());
        api.perform(multipart(HttpMethod.PUT, photoPath).file(photo).with(OWNER))
                .andExpect(status().isNoContent());

        assertThat(db.queryForObject("select data from event_photos where event_id = ?", byte[].class, id))
                .isEqualTo(png);
        api.perform(get(photoPath)).andExpect(status().isNotFound());
        api.perform(get(photoPath).with(OTHER)).andExpect(status().isNotFound());
        api.perform(get(photoPath).with(ADMIN)).andExpect(status().isOk());
        api.perform(get(photoPath).with(OWNER)).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andExpect(content().bytes(png));

        api.perform(delete(photoPath).with(OWNER)).andExpect(status().isNoContent());
        api.perform(get(photoPath).with(OWNER)).andExpect(status().isNotFound());
        api.perform(multipart(HttpMethod.PUT, photoPath).file(photo).with(OWNER))
                .andExpect(status().isNoContent());
        call(post("/api/events/" + id + "/submit"), OWNER, null).andExpect(status().isOk());
        call(post("/api/events/" + id + "/approve"), ADMIN, null).andExpect(status().isOk());
        api.perform(get(photoPath)).andExpect(status().isOk()).andExpect(content().bytes(png));
        api.perform(get("/api/events/" + id)).andExpect(jsonPath("$.coverPhotoUrl").value(photoPath));
        api.perform(get("/api/events")).andExpect(jsonPath("$.events[0].coverPhotoUrl").value(photoPath));
        api.perform(delete(photoPath).with(OWNER)).andExpect(status().isConflict());
    }

    @Test
    void numberedSeatsSurviveEditAndReachInventoryOnPublication() throws Exception {
        String original = """
                [{"code":"VIP","name":"VIP","price":800,"capacity":2,"seats":[" A1 ","A2"]},
                 {"code":"FOSSE","name":"Fosse","price":150,"capacity":90}]
                """;
        long id = create("Concert numéroté", "Rabat", original);
        call(get("/api/events/mine"), OWNER, null)
                .andExpect(jsonPath("$[0].ticketCategories[0].seats[0]").value("A1"));
        String edited = original.replace("A2", "A3");
        call(put("/api/events/" + id), OWNER, body("Concert numéroté", "Rabat", edited))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketCategories[0].seats[1]").value("A3"));
        call(post("/api/events/" + id + "/submit"), OWNER, null).andExpect(status().isOk());
        call(post("/api/events/" + id + "/approve"), ADMIN, null).andExpect(status().isOk());
        verify(inventory).createStock(id, List.of(new StockCategory("VIP", 2, List.of("A1", "A3")),
                new StockCategory("FOSSE", 90)));
    }

    @Test
    void rejectsIncompletePlansAndDuplicateSeatsAcrossCategories() throws Exception {
        String incomplete = """
                [{"code":"VIP","name":"VIP","price":800,"capacity":2,"seats":["A1"]}]
                """;
        call(post("/api/events"), OWNER, body("Plan incomplet", "Rabat", incomplete))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['ticketCategories[0].seats']").exists());
        String duplicate = """
                [{"code":"VIP","name":"VIP","price":800,"capacity":1,"seats":["A1"]},
                 {"code":"STANDARD","name":"Standard","price":150,"capacity":1,"seats":[" A1 "]}]
                """;
        call(post("/api/events"), OWNER, body("Plan doublon", "Rabat", duplicate))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['ticketCategories[1].seats']").exists());
    }

    @Test
    void fullLifeCycle() throws Exception {
        long id = create("Concert", "Tanger", TWO_PRICES);
        search("").andExpect(jsonPath("$.events", hasSize(0)));

        call(post("/api/events/" + id + "/submit"), OWNER, null).andExpect(jsonPath("$.status").value("EN_ATTENTE"));
        call(get("/api/events/pending"), ADMIN, null).andExpect(jsonPath("$[0].id").value(id));
        call(post("/api/events/" + id + "/approve"), ADMIN, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLIE"))
                .andExpect(jsonPath("$.ticketCategories[0].available").value(10));
        verify(inventory).createStock(id, List.of(new StockCategory("VIP", 10), new StockCategory("PELOUSE", 90)));
        // Le résultat vide était en cache : la publication l'a remplacé
        search("").andExpect(jsonPath("$.events", hasSize(1))).andExpect(jsonPath("$.events[0].minPrice").value(150));

        jobs.openAndClose();
        assertStatus(id, "PUBLIE");
        db.update("update events set sales_open_at = ? where id = ?", LocalDateTime.now().minusMinutes(1), id);
        jobs.openAndClose();
        assertStatus(id, "VENTES_OUVERTES");

        when(inventory.availability(id)).thenReturn(Optional.of(Map.of("VIP", 0L, "PELOUSE", 0L)));
        jobs.readStock();
        assertStatus(id, "COMPLET");
        when(inventory.availability(id)).thenReturn(Optional.of(Map.of("VIP", 2L, "PELOUSE", 0L)));
        jobs.readStock();
        call(get("/api/events/" + id), null, null).andExpect(jsonPath("$.status").value("VENTES_OUVERTES"))
                .andExpect(jsonPath("$.ticketCategories[0].available").value(2));

        db.update("update events set event_date = ? where id = ?", LocalDateTime.now().minusHours(3), id);
        jobs.openAndClose();
        assertStatus(id, "VENTES_OUVERTES");
        db.update("update events set event_date = ? where id = ?", LocalDateTime.now().minusHours(5), id);
        jobs.openAndClose();
        call(get("/api/events/" + id), null, null).andExpect(status().isNotFound());
        call(get("/api/events/" + id), OWNER, null).andExpect(jsonPath("$.status").value("TERMINE"));
        search("").andExpect(jsonPath("$.events", hasSize(0)));
    }

    @Test
    void bookingFieldsAreKeptAndPriceIsNullWhenItVaries() throws Exception {
        long single = published("Match", "Rabat", "[{\"code\":\"GA\",\"name\":\"Unique\",\"price\":120.5,\"capacity\":5}]");
        call(get("/api/events/" + single), null, null).andExpect(jsonPath("$.price").value(120.5))
                .andExpect(jsonPath("$.title").value("Match")).andExpect(jsonPath("$.city").value("Rabat"))
                .andExpect(result -> LocalDateTime.parse(
                        json.readTree(result.getResponse().getContentAsString()).get("eventDate").asText()));
        long several = published("Concert", "Rabat", TWO_PRICES);
        call(get("/api/events/" + several), null, null).andExpect(jsonPath("$.price").value(nullValue()));
    }

    @Test
    void rolesAndOwnershipAreEnforced() throws Exception {
        String body = body("Concert", "Tanger", TWO_PRICES);
        call(post("/api/events"), null, body).andExpect(status().isUnauthorized());
        call(post("/api/events"), CLIENT, body).andExpect(status().isForbidden());
        long id = create("Concert", "Tanger", TWO_PRICES);
        call(get("/api/events/" + id), null, null).andExpect(status().isNotFound());
        call(get("/api/events/" + id), OTHER, null).andExpect(status().isNotFound());
        call(put("/api/events/" + id), OTHER, body).andExpect(status().isForbidden());
        call(post("/api/events/" + id + "/submit"), OTHER, null).andExpect(status().isForbidden());
        call(post("/api/events/" + id + "/submit"), OWNER, null).andExpect(status().isOk());
        for (String action : List.of("approve", "reject", "suspend", "resume", "cancel")) {
            call(post("/api/events/" + id + "/" + action), OWNER, REASON).andExpect(status().isForbidden());
        }
        call(get("/api/events/pending"), OWNER, null).andExpect(status().isForbidden());
        call(get("/api/organizers"), OWNER, null).andExpect(status().isForbidden());
        call(post("/api/organizers/org1/approve"), OWNER, null).andExpect(status().isForbidden());
        call(get("/api/events/mine"), OTHER, null).andExpect(jsonPath("$", hasSize(0)));
        assertStatus(id, "EN_ATTENTE");
    }

    @Test
    void organizerMustBeApprovedFirst() throws Exception {
        RequestPostProcessor newcomer = user("org3", "ORGANIZER");
        String body = body("Concert", "Tanger", TWO_PRICES);
        call(post("/api/events"), newcomer, body).andExpect(status().isForbidden());
        call(put("/api/organizers/me"), newcomer, "{\"companyName\":\"Neuf\"}")
                .andExpect(jsonPath("$.status").value("EN_ATTENTE")).andExpect(jsonPath("$.email").value("org3@example.com"));
        call(post("/api/events"), newcomer, body).andExpect(status().isForbidden());
        call(get("/api/organizers"), ADMIN, null).andExpect(jsonPath("$[*].id", contains("org3")));
        call(post("/api/organizers/org3/reject"), ADMIN, REASON).andExpect(jsonPath("$.status").value("REFUSE"));
        call(put("/api/organizers/me"), newcomer, "{\"companyName\":\"Neuf\"}")
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"));
        call(post("/api/organizers/org3/approve"), ADMIN, null).andExpect(status().isOk());
        call(post("/api/events"), newcomer, body).andExpect(status().isCreated());
    }

    @Test
    void rejectedEventCanBeCorrectedAndOnlyDraftsAreEditable() throws Exception {
        long id = create("Concert", "Tanger", TWO_PRICES);
        call(post("/api/events/" + id + "/submit"), OWNER, null);
        String corrected = body("Concert corrigé", "Tanger", TWO_PRICES);
        call(put("/api/events/" + id), OWNER, corrected).andExpect(status().isConflict());
        call(post("/api/events/" + id + "/submit"), OWNER, null).andExpect(status().isConflict());
        call(post("/api/events/" + id + "/reject"), ADMIN, REASON).andExpect(jsonPath("$.status").value("BROUILLON"));
        call(get("/api/events/" + id), OWNER, null).andExpect(jsonPath("$.reason").value("Photo manquante"));
        call(put("/api/events/" + id), OWNER, corrected).andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketCategories", hasSize(2)));
        assertThat(db.queryForObject("select count(*) from ticket_categories where event_id = ?", Integer.class, id))
                .isEqualTo(2);
        call(post("/api/events/" + id + "/submit"), OWNER, null).andExpect(status().isOk());
    }

    @Test
    void inconsistentDataIsReportedFieldByField() throws Exception {
        String late = body("Concert", "Tanger",
                "[{\"code\":\"A\",\"name\":\"a\",\"price\":1,\"capacity\":1},{\"code\":\"A\",\"name\":\"b\",\"price\":1,\"capacity\":1}]")
                .replaceFirst("\"salesOpenAt\":\"[^\"]*\"",
                        "\"salesOpenAt\":\"" + LocalDateTime.now().plusDays(30).minusMinutes(30) + "\"");
        call(post("/api/events"), OWNER, late).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.salesOpenAt").exists())
                .andExpect(jsonPath("$.errors.ticketCategories").exists());
        call(post("/api/events"), OWNER, body("", "Tanger",
                "[{\"code\":\"A\",\"name\":\"a\",\"price\":1,\"capacity\":100001}]")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors['ticketCategories[0].capacity']").exists());
        assertThat(events.count()).isZero();
    }

    @Test
    void eventStaysPendingWhenInventoryIsDown() throws Exception {
        long id = create("Concert", "Tanger", TWO_PRICES);
        call(post("/api/events/" + id + "/submit"), OWNER, null);
        doThrow(new ResourceAccessException("Inventory arrêté")).when(inventory).createStock(anyLong(), any());
        call(post("/api/events/" + id + "/approve"), ADMIN, null).andExpect(status().isServiceUnavailable());
        assertStatus(id, "EN_ATTENTE");
        doNothing().when(inventory).createStock(anyLong(), any());
        call(post("/api/events/" + id + "/approve"), ADMIN, null).andExpect(jsonPath("$.status").value("PUBLIE"));
        call(post("/api/events/" + id + "/approve"), ADMIN, null).andExpect(status().isConflict());
        verify(inventory, times(2)).createStock(anyLong(), any());
    }

    @Test
    void suspendedEventIsHiddenThenResumes() throws Exception {
        long id = published("Concert", "Tanger", TWO_PRICES);
        call(post("/api/events/" + id + "/suspend"), ADMIN, REASON).andExpect(jsonPath("$.status").value("SUSPENDU"));
        call(get("/api/events/" + id), CLIENT, null).andExpect(status().isNotFound());
        db.update("update events set sales_open_at = ? where id = ?", LocalDateTime.now().minusMinutes(1), id);
        jobs.openAndClose();
        assertStatus(id, "SUSPENDU");
        call(post("/api/events/" + id + "/resume"), ADMIN, null).andExpect(jsonPath("$.status").value("VENTES_OUVERTES"));
    }

    @Test
    void cancelledEventIsRefundedEvenIfPaymentThenBookingWereDown() throws Exception {
        long id = published("Concert", "Tanger", TWO_PRICES);
        doThrow(new ResourceAccessException("Payment arrêté")).when(payment).cancelEvent(id);
        call(post("/api/events/" + id + "/cancel"), ADMIN, null).andExpect(jsonPath("$.status").value("ANNULE"));
        jobs.retryRefunds();
        verify(booking, never()).cancelEvent(id); // jamais « remboursée » avant que Payment ait répondu
        doNothing().when(payment).cancelEvent(id);
        doThrow(new ResourceAccessException("Booking arrêté")).doNothing().when(booking).cancelEvent(id);
        jobs.retryRefunds();
        jobs.retryRefunds();
        jobs.retryRefunds();
        verify(payment, times(4)).cancelEvent(id);
        verify(booking, times(2)).cancelEvent(id);
        call(post("/api/events/" + id + "/cancel"), ADMIN, null).andExpect(status().isConflict());
    }

    @Test
    void searchFiltersAndPages() throws Exception {
        published("Concert", "Tanger", TWO_PRICES);
        published("Match", "Rabat", "[{\"code\":\"GA\",\"name\":\"Unique\",\"price\":300,\"capacity\":5}]");
        search("?city=tanger").andExpect(jsonPath("$.events[*].title", contains("Concert")));
        search("?category=MATCH").andExpect(jsonPath("$.events", hasSize(0)));
        search("?category=CONCERT").andExpect(jsonPath("$.totalEvents").value(2));
        search("?minPrice=200&maxPrice=400").andExpect(jsonPath("$.events[*].title", contains("Match")));
        search("?minPrice=700").andExpect(jsonPath("$.events[*].title", contains("Concert")));
        String day = LocalDateTime.now().plusDays(30).toLocalDate().toString();
        search("?from=" + day + "&to=" + day).andExpect(jsonPath("$.events", hasSize(2)));
        search("?to=" + LocalDateTime.now().toLocalDate()).andExpect(jsonPath("$.events", hasSize(0)));
        search("?category=INCONNU").andExpect(status().isBadRequest());
        for (int i = 0; i < 11; i++) {
            published("Soirée " + i, "Fès", TWO_PRICES);
        }
        search("").andExpect(jsonPath("$.events", hasSize(12))).andExpect(jsonPath("$.totalPages").value(2));
        search("?page=1").andExpect(jsonPath("$.events", hasSize(1)));
    }

    @Test
    void stockIsNotReadBeforeSalesOpen() throws Exception {
        published("Concert", "Tanger", TWO_PRICES);
        jobs.readStock();
        verify(inventory, never()).availability(anyLong());
    }

    private long published(String title, String city, String tickets) throws Exception {
        long id = create(title, city, tickets);
        call(post("/api/events/" + id + "/submit"), OWNER, null).andExpect(status().isOk());
        call(post("/api/events/" + id + "/approve"), ADMIN, null).andExpect(status().isOk());
        return id;
    }

    private long create(String title, String city, String tickets) throws Exception {
        String created = call(post("/api/events"), OWNER, body(title, city, tickets)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("BROUILLON")).andReturn().getResponse().getContentAsString();
        return json.readTree(created).get("id").asLong();
    }

    private void assertStatus(long id, String expected) throws Exception {
        call(get("/api/events/" + id), ADMIN, null).andExpect(jsonPath("$.status").value(expected));
    }

    private ResultActions search(String query) throws Exception {
        return api.perform(get("/api/events" + query));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, RequestPostProcessor user, String body)
            throws Exception {
        if (user != null) {
            request.with(user);
        }
        return api.perform(body == null ? request : request.contentType("application/json").content(body));
    }

    private static String body(String title, String city, String tickets) {
        LocalDateTime date = LocalDateTime.now().plusDays(30).withNano(0);
        return """
                {"title":"%s","description":"...","category":"CONCERT","city":"%s","venue":"Grand stade",
                 "eventDate":"%s","salesOpenAt":"%s","flashSale":true,"ticketCategories":%s}
                """.formatted(title, city, date, date.minusDays(10), tickets);
    }

    /** Jeton au format Keycloak, avec la vraie conversion des rôles. */
    private static RequestPostProcessor user(String id, String role) {
        return jwt().jwt(j -> j.subject(id).claim("email", id + "@example.com")
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(SecurityConfig::keycloakRoles);
    }
}
