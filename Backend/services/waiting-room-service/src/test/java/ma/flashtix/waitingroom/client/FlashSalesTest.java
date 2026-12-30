package ma.flashtix.waitingroom.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class FlashSalesTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

    private final Clock clock = mock(Clock.class);
    private MockRestServiceServer catalog;
    private FlashSales flashSales;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        RestClient.Builder builder = RestClient.builder();
        catalog = MockRestServiceServer.bindTo(builder).build();
        flashSales = new FlashSales(builder, clock);
    }

    @Test
    void acceptsAnOpenFlashSaleAndAsksCatalogOnlyOnceEveryTenSeconds() {
        catalogAnswers("VENTES_OUVERTES", "true");
        flashSales.requireOpen(7);
        flashSales.requireOpen(7);
        catalog.verify();

        catalog.reset();
        catalogAnswers("TERMINE", "true");
        when(clock.instant()).thenReturn(NOW.plusSeconds(11));
        assertThat(refusal()).isEqualTo(HttpStatus.CONFLICT);
        catalog.verify();
    }

    @Test
    void acceptsASoldOutFlashSale() {
        catalogAnswers("COMPLET", "true");
        assertThatCode(() -> flashSales.requireOpen(7)).doesNotThrowAnyException();
    }

    @Test
    void refusesNormalSales() {
        catalogAnswers("VENTES_OUVERTES", "false");
        assertThat(refusal()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void refusesBeforeOpeningButSeesTheOpeningAtOnce() {
        catalogAnswers("PUBLIE", "true");
        assertThat(refusal()).isEqualTo(HttpStatus.CONFLICT);

        catalog.reset();
        catalogAnswers("VENTES_OUVERTES", "true");
        assertThatCode(() -> flashSales.requireOpen(7)).doesNotThrowAnyException();
    }

    @Test
    void refusesUnknownEventsAndReportsAnOutage() {
        catalog.expect(requestTo("http://catalog-service/api/events/7")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(refusal()).isEqualTo(HttpStatus.NOT_FOUND);

        catalog.reset();
        catalog.expect(requestTo("http://catalog-service/api/events/7")).andRespond(withServerError());
        assertThat(refusal()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private void catalogAnswers(String status, String flashSale) {
        catalog.expect(requestTo("http://catalog-service/api/events/7")).andRespond(withSuccess(
                "{\"id\":7,\"title\":\"Concert\",\"status\":\"" + status + "\",\"flashSale\":" + flashSale + "}",
                MediaType.APPLICATION_JSON));
    }

    private Object refusal() {
        return catchThrowableOfType(() -> flashSales.requireOpen(7), ResponseStatusException.class).getStatusCode();
    }
}
