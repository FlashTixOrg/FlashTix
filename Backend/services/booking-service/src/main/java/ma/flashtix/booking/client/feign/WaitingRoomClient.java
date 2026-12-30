package ma.flashtix.booking.client.feign;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Waiting-room vérifie aussi que le jeton d'entrée appartient au client du JWT. */
@FeignClient(name = "waiting-room-service", configuration = ClientTokenInterceptor.class)
interface WaitingRoomClient {

    record TokenValidation(boolean valid, String reason) {
    }

    @GetMapping("/api/queue/tokens/{token}/validate")
    TokenValidation validate(@PathVariable("token") String token, @RequestParam("eventId") Long eventId);

    @DeleteMapping("/api/queue/{eventId}")
    void leave(@PathVariable("eventId") Long eventId);
}
