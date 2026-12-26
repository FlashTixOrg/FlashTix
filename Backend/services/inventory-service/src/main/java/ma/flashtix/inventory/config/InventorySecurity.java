package ma.flashtix.inventory.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class InventorySecurity {
    @Bean
    SecurityFilterChain inventoryFilterChain(HttpSecurity http,
            @Value("${inventory.booking-client-id:booking-service}") String bookingClientId,
            @Value("${inventory.catalog-client-id:catalog-service}") String catalogClientId) throws Exception {
        http.csrf(csrf -> csrf.ignoringRequestMatchers("/internal/inventory/**", "/api/inventory/**"))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/internal/inventory/events/*/stock", "/internal/inventory/events/*/availability").access((authentication, context) ->
                                new AuthorizationDecision(authentication.get() instanceof JwtAuthenticationToken jwt
                                        && catalogClientId.equals(jwt.getToken().getClaimAsString("azp"))))
                        .requestMatchers("/internal/inventory/holds/**").access((authentication, context) ->
                                new AuthorizationDecision(authentication.get() instanceof JwtAuthenticationToken jwt
                                        && bookingClientId.equals(jwt.getToken().getClaimAsString("azp"))))
                        .requestMatchers("/internal/inventory/**").denyAll()
                        .anyRequest().permitAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()));
        return http.build();
    }
}
