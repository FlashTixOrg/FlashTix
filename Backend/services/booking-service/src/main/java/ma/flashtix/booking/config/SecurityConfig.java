package ma.flashtix.booking.config;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.http.HttpMethod;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Le service revérifie lui-même le jeton Keycloak (la Gateway ne fait que filtrer).
 * Les rôles Keycloak (realm_access.roles et resource_access.*.roles) deviennent
 * des autorités ROLE_xxx.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Value("${booking.catalog-client-id:catalog-service}") String catalog) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/bookings/**").hasRole("CLIENT")
                .requestMatchers(HttpMethod.PUT, "/internal/bookings/events/*/cancellation").access(calledBy(catalog))
                .requestMatchers(HttpMethod.POST, "/internal/bookings/sales", "/internal/bookings/sales/ranking").access(calledBy(catalog))
                .requestMatchers("/internal/**").denyAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt ->
                jwt.jwtAuthenticationConverter(keycloakAuthenticationConverter())))
            .httpBasic(b -> b.disable());
        return http.build();
    }

    /** Jeton de service Keycloak (claim {@code azp}), comme pour Payment et Inventory. */
    private static AuthorizationManager<RequestAuthorizationContext> calledBy(String clientId) {
        return (authentication, context) -> new AuthorizationDecision(
                authentication.get() instanceof JwtAuthenticationToken jwt
                        && clientId.equals(jwt.getToken().getClaimAsString("azp")));
    }

    @Bean
    public JwtAuthenticationConverter keycloakAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(SecurityConfig::keycloakRoles);
        return converter;
    }

    @SuppressWarnings("unchecked")
    public static Collection<GrantedAuthority> keycloakRoles(Jwt jwt) {
        List<String> roles = new ArrayList<>();
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess != null && realmAccess.get("roles") instanceof Collection<?> r) {
            r.forEach(role -> roles.add(String.valueOf(role)));
        }
        Map<String, Object> resourceAccess = jwt.getClaimAsMap("resource_access");
        if (resourceAccess != null) {
            resourceAccess.values().forEach(client -> {
                if (client instanceof Map<?, ?> m && m.get("roles") instanceof Collection<?> r) {
                    r.forEach(role -> roles.add(String.valueOf(role)));
                }
            });
        }
        return roles.stream()
                .map(role -> role.toUpperCase().startsWith("ROLE_") ? role.toUpperCase() : "ROLE_" + role.toUpperCase())
                .distinct()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(role))
                .toList();
    }
}
