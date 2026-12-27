package ma.flashtix.booking.client.feign;

import ma.flashtix.booking.client.WaitingRoomGateway;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class FeignWaitingRoomGateway implements WaitingRoomGateway {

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
}
