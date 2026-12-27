package ma.flashtix.waitingroom.web;

import ma.flashtix.waitingroom.service.WaitingRoomService;
import ma.flashtix.waitingroom.web.dto.QueueStatsResponse;
import ma.flashtix.waitingroom.web.dto.QueueStatusResponse;
import ma.flashtix.waitingroom.web.dto.TokenValidationResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API de la salle d'attente. Le client est identifié par le {@code sub} de son JWT,
 * jamais par un paramètre de la requête.
 */
@RestController
@RequestMapping("/api/queue")
public class WaitingRoomController {

    private final WaitingRoomService waitingRoom;

    public WaitingRoomController(WaitingRoomService waitingRoom) {
        this.waitingRoom = waitingRoom;
    }

    @GetMapping("/ping")
    public String ping() {
        return "Waiting-Room Service is UP!";
    }

    /** Rejoindre la file (idempotent : un second appel conserve la position). */
    @PostMapping("/{eventId}/join")
    public QueueStatusResponse join(@PathVariable long eventId, @AuthenticationPrincipal Jwt jwt) {
        return waitingRoom.join(eventId, jwt.getSubject());
    }

    /** À interroger toutes les 3 s par le front : position, attente estimée, ou jeton d'entrée. */
    @GetMapping("/{eventId}/status")
    public QueueStatusResponse status(@PathVariable long eventId, @AuthenticationPrincipal Jwt jwt) {
        return waitingRoom.status(eventId, jwt.getSubject());
    }

    @DeleteMapping("/{eventId}")
    public ResponseEntity<Void> leave(@PathVariable long eventId, @AuthenticationPrincipal Jwt jwt) {
        waitingRoom.leave(eventId, jwt.getSubject());
        return ResponseEntity.noContent().build();
    }

    /**
     * Appelé par Booking (OpenFeign, jeton du client propagé) avant de verrouiller des places.
     * Répond toujours 200 ; le champ {@code valid} porte le verdict.
     */
    @GetMapping("/tokens/{token}/validate")
    public TokenValidationResponse validate(@PathVariable String token,
                                            @RequestParam long eventId,
                                            @AuthenticationPrincipal Jwt jwt) {
        return waitingRoom.validateToken(token, eventId, jwt.getSubject());
    }

    @GetMapping("/{eventId}/stats")
    public QueueStatsResponse stats(@PathVariable long eventId) {
        return waitingRoom.stats(eventId);
    }
}
