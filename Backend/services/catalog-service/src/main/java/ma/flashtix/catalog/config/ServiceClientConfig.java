package ma.flashtix.catalog.config;

import java.time.Duration;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.client.RestClient;

/** Appels vers Inventory et Payment : adresse trouvée par Eureka, jeton de service obtenu chez Keycloak. */
@Configuration
public class ServiceClientConfig {

    private static final String REGISTRATION = "catalog-service";

    @Bean
    public OAuth2AuthorizedClientManager serviceTokens(ClientRegistrationRepository registrations,
                                                       OAuth2AuthorizedClientService clients) {
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        return manager;
    }

    @Bean
    @LoadBalanced
    public RestClient.Builder serviceRestClientBuilder(OAuth2AuthorizedClientManager serviceTokens) {
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Duration.ofSeconds(2));
        http.setReadTimeout(Duration.ofSeconds(30)); // créer le stock d'un grand événement prend quelques secondes
        return RestClient.builder().requestFactory(http).requestInterceptor(bearerToken(serviceTokens));
    }

    /** Le jeton est gardé en mémoire et renouvelé quand il expire. */
    static ClientHttpRequestInterceptor bearerToken(OAuth2AuthorizedClientManager tokens) {
        return (request, body, execution) -> {
            OAuth2AuthorizedClient client = tokens.authorize(OAuth2AuthorizeRequest
                    .withClientRegistrationId(REGISTRATION).principal(REGISTRATION).build());
            request.getHeaders().setBearerAuth(client.getAccessToken().getTokenValue());
            return execution.execute(request, body);
        };
    }
}
