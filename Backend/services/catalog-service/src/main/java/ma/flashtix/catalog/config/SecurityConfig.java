package ma.flashtix.catalog.config;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/** Lecture publique ; création par un ORGANIZER ; modération par un ADMIN. La propriété est vérifiée dans EventService. */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/events/mine", "/api/events/mine/sales").hasRole("ORGANIZER")
                .requestMatchers(HttpMethod.GET, "/api/events/pending").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/events", "/api/events/*", "/api/events/*/photo").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/events", "/api/events/*/submit").hasRole("ORGANIZER")
                .requestMatchers(HttpMethod.PUT, "/api/events/*", "/api/events/*/photo").hasRole("ORGANIZER")
                .requestMatchers(HttpMethod.DELETE, "/api/events/*/photo").hasRole("ORGANIZER")
                .requestMatchers(HttpMethod.POST, "/api/events/*/*").hasRole("ADMIN")
                .requestMatchers("/api/organizers/me").hasRole("ORGANIZER")
                .requestMatchers("/api/organizers/**").hasRole("ADMIN")
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt ->
                jwt.jwtAuthenticationConverter(keycloakAuthenticationConverter())));
        return http.build();
    }

    @Bean
    public JwtAuthenticationConverter keycloakAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(SecurityConfig::keycloakRoles);
        return converter;
    }

    /** realm_access.roles et resource_access.*.roles deviennent des autorités ROLE_xxx, comme dans Booking. */
    public static Collection<GrantedAuthority> keycloakRoles(Jwt jwt) {
        List<String> roles = new ArrayList<>();
        addRoles(jwt.getClaimAsMap("realm_access"), roles);
        Map<String, Object> resourceAccess = jwt.getClaimAsMap("resource_access");
        if (resourceAccess != null) {
            resourceAccess.values().forEach(client -> addRoles(client, roles));
        }
        return roles.stream()
                .map(String::toUpperCase)
                .map(role -> role.startsWith("ROLE_") ? role : "ROLE_" + role)
                .distinct()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(role))
                .toList();
    }

    private static void addRoles(Object access, List<String> roles) {
        if (access instanceof Map<?, ?> map && map.get("roles") instanceof Collection<?> names) {
            names.forEach(name -> roles.add(String.valueOf(name)));
        }
    }
}
