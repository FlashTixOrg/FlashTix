package ma.flashtix.waitingroom.web;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import ma.flashtix.waitingroom.config.SecurityConfig;
import ma.flashtix.waitingroom.service.QueueState;
import ma.flashtix.waitingroom.service.WaitingRoomService;
import ma.flashtix.waitingroom.web.dto.QueueStatusResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(controllers = WaitingRoomController.class, properties = {
        "spring.cloud.config.enabled=false", "eureka.client.enabled=false"})
@Import(SecurityConfig.class)
class WaitingRoomControllerTest {

    @Autowired
    MockMvc mvc;

    @MockBean
    WaitingRoomService waitingRoom;

    @MockBean
    JwtDecoder jwtDecoder;

    @Test
    void clientJoinsWithIdentityFromJwt() throws Exception {
        when(waitingRoom.join(42, "sara-sub")).thenReturn(
                new QueueStatusResponse(42, QueueState.WAITING, 4532L, 546L, null, null, true));

        mvc.perform(post("/api/queue/42/join").with(jwt()
                        .jwt(j -> j.subject("sara-sub").claim("realm_access", Map.of("roles", List.of("CLIENT"))))
                        .authorities(SecurityConfig::keycloakRoles))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("WAITING"))
                .andExpect(jsonPath("$.position").value(4532));

        verify(waitingRoom).join(42, "sara-sub");
    }

    @Test
    void refusalReasonIsReadable() throws Exception {
        when(waitingRoom.join(42, "sara")).thenThrow(
                new ResponseStatusException(HttpStatus.CONFLICT, "Les ventes ne sont pas ouvertes"));

        mvc.perform(post("/api/queue/42/join").with(jwt()
                        .jwt(j -> j.subject("sara").claim("realm_access", Map.of("roles", List.of("CLIENT"))))
                        .authorities(SecurityConfig::keycloakRoles)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Les ventes ne sont pas ouvertes"));
    }

    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(post("/api/queue/42/join")).andExpect(status().isUnauthorized());
    }

    @Test
    void organizerCannotJoinButCanSeeStats() throws Exception {
        var organizer = jwt().jwt(j -> j.subject("org").claim("realm_access", Map.of("roles", List.of("ORGANIZER"))))
                .authorities(SecurityConfig::keycloakRoles);

        mvc.perform(post("/api/queue/42/join").with(organizer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/queue/42/stats").with(organizer)).andExpect(status().isOk());
    }

    @Test
    void pingIsPublic() throws Exception {
        mvc.perform(get("/api/queue/ping")).andExpect(status().isOk());
    }
}
