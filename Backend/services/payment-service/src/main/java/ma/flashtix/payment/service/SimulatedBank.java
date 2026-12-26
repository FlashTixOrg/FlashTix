package ma.flashtix.payment.service;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Remplace la vraie banque. {@code payment.failure-rate} : part des paiements refusés, de 0 à 1. */
@Component
public class SimulatedBank {

    private static final List<String> REFUSALS = List.of("Carte refusée", "Solde insuffisant", "Carte expirée");

    private final double failureRate;

    public SimulatedBank(@Value("${payment.failure-rate:0}") double failureRate) {
        if (!(failureRate >= 0 && failureRate <= 1)) {
            throw new IllegalArgumentException("payment.failure-rate doit être compris entre 0 et 1");
        }
        this.failureRate = failureRate;
    }

    /** @return le motif du refus, ou null si le débit est accepté */
    public String charge() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return random.nextDouble() < failureRate ? REFUSALS.get(random.nextInt(REFUSALS.size())) : null;
    }
}
