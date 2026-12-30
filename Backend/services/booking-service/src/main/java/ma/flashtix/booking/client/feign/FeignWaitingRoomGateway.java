package ma.flashtix.booking.client.feign;

import ma.flashtix.booking.client.WaitingRoomGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class FeignWaitingRoomGateway implements WaitingRoomGateway {

    private static final Logger log = LoggerFactory.getLogger(FeignWaitingRoomGateway.class);

    private final WaitingRoomClient waitingRoom;

    FeignWaitingRoomGateway(WaitingRoomClient waitingRoom) {
        this.waitingRoom = waitingRoom;
    }

    @Override
    public boolean isAdmitted(String entryToken, Long eventId) {
        if (entryToken == null || entryToken.isBlank()) {
            return false;
        }
        try {
            return waitingRoom.validate(entryToken, eventId).valid();
        } catch (RuntimeException e) { // service ou Keycloak en panne
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Salle d'attente indisponible, réessayez", e);
        }
    }

    @Override
    public void endTurn(Long eventId) {
        try {
            waitingRoom.leave(eventId);
        } catch (RuntimeException e) { // la commande est déjà enregistrée ; le jeton expirera tout seul
            log.warn("Jeton d'entrée non rendu pour l'événement {}", eventId, e);
        }
    }
}
