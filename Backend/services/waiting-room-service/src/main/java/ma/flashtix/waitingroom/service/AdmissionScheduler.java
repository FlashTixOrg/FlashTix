package ma.flashtix.waitingroom.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Admission périodique : toutes les {@code waiting-room.admission-interval} (6 s par défaut). */
@Component
@ConditionalOnProperty(name = "waiting-room.admission-enabled", havingValue = "true", matchIfMissing = true)
public class AdmissionScheduler {

    private static final Logger log = LoggerFactory.getLogger(AdmissionScheduler.class);

    private final WaitingRoomService waitingRoom;

    public AdmissionScheduler(WaitingRoomService waitingRoom) {
        this.waitingRoom = waitingRoom;
    }

    @Scheduled(fixedRateString = "${waiting-room.admission-interval:PT6S}")
    public void admit() {
        try {
            waitingRoom.admitNextBatches();
        } catch (RuntimeException e) {
            // Redis indisponible, par exemple : on réessaiera au prochain passage.
            log.warn("Admission ignorée ce tour-ci : {}", e.getMessage());
        }
    }
}
