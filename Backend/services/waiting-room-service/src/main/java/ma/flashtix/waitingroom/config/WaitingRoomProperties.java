package ma.flashtix.waitingroom.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réglages de la salle d'attente (préfixe {@code waiting-room}).
 *
 * Par défaut : 50 personnes admises toutes les 6 s, soit 500 par minute,
 * avec un jeton d'entrée valable 10 minutes.
 *
 * @param batchSize         nombre de clients admis à chaque passage
 * @param admissionInterval intervalle entre deux admissions (format ISO-8601, ex. PT6S)
 * @param tokenTtl          durée de validité du jeton d'entrée
 * @param admissionEnabled  active le planificateur d'admission (désactivé dans certains tests)
 */
@ConfigurationProperties(prefix = "waiting-room")
public record WaitingRoomProperties(
        @DefaultValue("50") int batchSize,
        @DefaultValue("PT6S") Duration admissionInterval,
        @DefaultValue("PT10M") Duration tokenTtl,
        @DefaultValue("true") boolean admissionEnabled) {

    public WaitingRoomProperties {
        if (batchSize < 1) {
            throw new IllegalArgumentException("waiting-room.batch-size doit être >= 1");
        }
        if (admissionInterval.isNegative() || admissionInterval.isZero()) {
            throw new IllegalArgumentException("waiting-room.admission-interval doit être > 0");
        }
    }

    /** Débit d'admission exprimé en personnes par minute (pour l'affichage). */
    public long admissionsPerMinute() {
        return Math.round(batchSize * 60_000.0 / admissionInterval.toMillis());
    }
}
