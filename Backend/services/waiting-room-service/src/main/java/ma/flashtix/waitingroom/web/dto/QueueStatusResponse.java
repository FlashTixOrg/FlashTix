package ma.flashtix.waitingroom.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import ma.flashtix.waitingroom.service.QueueState;

/**
 * Situation d'un client dans la file d'un événement.
 *
 * @param position             rang dans la file (1 = prochain admis) ; null si non WAITING
 * @param estimatedWaitSeconds attente estimée ; null si non WAITING
 * @param entryToken           jeton d'entrée ; seulement si ADMITTED
 * @param tokenExpiresAt       fin de validité du jeton ; seulement si ADMITTED
 * @param newlyJoined          true si l'appel vient d'inscrire le client (join uniquement)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record QueueStatusResponse(
        long eventId,
        QueueState state,
        Long position,
        Long estimatedWaitSeconds,
        String entryToken,
        Instant tokenExpiresAt,
        Boolean newlyJoined) {
}
