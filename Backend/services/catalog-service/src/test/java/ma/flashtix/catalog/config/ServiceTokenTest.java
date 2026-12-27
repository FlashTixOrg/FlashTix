package ma.flashtix.catalog.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.web.client.RestClient;

/** Un seul jeton demandé à Keycloak (simulé ici), puis réutilisé pour les appels suivants. */
class ServiceTokenTest {

    @Test
    void callsCarryTheServiceToken() throws Exception {
        List<String> tokenRequests = new CopyOnWriteArrayList<>();
        List<String> authorizations = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/token", exchange -> {
            tokenRequests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"access_token\":\"abc\",\"token_type\":\"Bearer\",\"expires_in\":300}".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/service", exchange -> {
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://localhost:" + server.getAddress().getPort();
            var registrations = new InMemoryClientRegistrationRepository(ClientRegistration
                    .withRegistrationId("catalog-service").clientId("catalog-service").clientSecret("secret")
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).tokenUri(url + "/token").build());
            RestClient http = new ServiceClientConfig().serviceRestClientBuilder(new ServiceClientConfig()
                    .serviceTokens(registrations, new InMemoryOAuth2AuthorizedClientService(registrations))).build();
            http.put().uri(url + "/service").retrieve().toBodilessEntity();
            http.put().uri(url + "/service").retrieve().toBodilessEntity();
        } finally {
            server.stop(0);
        }
        assertThat(authorizations).containsExactly("Bearer abc", "Bearer abc");
        assertThat(tokenRequests).singleElement().asString().contains("grant_type=client_credentials");
    }
}
