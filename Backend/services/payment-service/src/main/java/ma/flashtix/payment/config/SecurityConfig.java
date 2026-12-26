package ma.flashtix.payment.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Seuls les autres services appellent Payment, avec leur jeton de service Keycloak (claim {@code azp}),
 * comme pour Inventory. Un client connecté ne peut pas déclencher un paiement directement.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Value("${payment.booking-client-id:booking-service}") String booking,
            @Value("${payment.catalog-client-id:catalog-service}") String catalog) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers(HttpMethod.POST, "/internal/payments").access(calledBy(booking))
                .requestMatchers(HttpMethod.PUT, "/internal/payments/bookings/*/refund").access(calledBy(booking))
                .requestMatchers(HttpMethod.PUT, "/internal/payments/events/*/cancellation").access(calledBy(catalog))
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
        return http.build();
    }

    private static AuthorizationManager<RequestAuthorizationContext> calledBy(String clientId) {
        return (authentication, context) -> new AuthorizationDecision(
                authentication.get() instanceof JwtAuthenticationToken jwt
                        && clientId.equals(jwt.getToken().getClaimAsString("azp")));
    }
}
