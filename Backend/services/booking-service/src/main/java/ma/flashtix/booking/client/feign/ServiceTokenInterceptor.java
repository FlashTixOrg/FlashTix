package ma.flashtix.booking.client.feign;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;

/**
 * Appels au nom de Booking : jeton de service Keycloak ({@code azp=booking-service}), gardé en mémoire
 * et renouvelé quand il expire. Sans @Configuration : utilisé seulement par les clients qui le demandent.
 */
class ServiceTokenInterceptor {

    private static final String REGISTRATION = "booking-service";

    @Bean
    RequestInterceptor serviceToken(OAuth2AuthorizedClientManager tokens) {
        return request -> {
            OAuth2AuthorizedClient client = tokens.authorize(OAuth2AuthorizeRequest
                    .withClientRegistrationId(REGISTRATION).principal(REGISTRATION).build());
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + client.getAccessToken().getTokenValue());
        };
    }
}
