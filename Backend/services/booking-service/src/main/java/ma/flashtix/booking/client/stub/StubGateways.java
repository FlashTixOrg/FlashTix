package ma.flashtix.booking.client.stub;

import java.util.List;
import ma.flashtix.booking.client.InventoryGateway;
import ma.flashtix.booking.client.WaitingRoomGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Bouchons provisoires : tout est accepté, donc RIEN n'empêche la double vente.
 * Sans {@code booking.stubs-enabled: true}, le service refuse de démarrer tant que
 * les vrais clients n'existent pas.
 */
@Configuration
@ConditionalOnProperty(name = "booking.stubs-enabled", havingValue = "true")
public class StubGateways {

    private static final Logger log = LoggerFactory.getLogger(StubGateways.class);

    public StubGateways() {
        log.warn("Bouchons actifs : jeton d'entrée non vérifié et places non verrouillées");
    }

    @Bean
    public WaitingRoomGateway stubWaitingRoomGateway() {
        return (entryToken, eventId) -> true;
    }

    @Bean
    public InventoryGateway stubInventoryGateway() {
        return new InventoryGateway() {
            @Override
            public boolean hold(Long bookingId, Long eventId, int quantity, List<String> seats) {
                return true;
            }

            @Override
            public void release(Long bookingId) {
                // rien n'est verrouillé
            }
        };
    }
}
