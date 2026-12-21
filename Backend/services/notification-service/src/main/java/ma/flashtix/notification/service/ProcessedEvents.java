package ma.flashtix.notification.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import ma.flashtix.notification.config.NotificationProperties;
import org.springframework.stereotype.Component;

/**
 * Idempotence des consommateurs : un même message (type + commande) n'envoie qu'un email,
 * même s'il est relivré par Kafka ou publié deux fois.
 *
 * Le service n'a pas de base de données : la mémoire est bornée (LRU) et perdue au
 * redémarrage. Comme les offsets sont validés après chaque message (ack-mode record),
 * un redémarrage ne relit pas les messages déjà traités.
 */
@Component
public class ProcessedEvents {

    private final Set<String> keys;

    public ProcessedEvents(NotificationProperties props) {
        int max = props.dedupCacheSize();
        this.keys = Collections.synchronizedSet(Collections.newSetFromMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > max;
            }
        }));
    }

    public boolean alreadyProcessed(NotificationType type, long bookingId) {
        return keys.contains(key(type, bookingId));
    }

    public void markProcessed(NotificationType type, long bookingId) {
        keys.add(key(type, bookingId));
    }

    private static String key(NotificationType type, long bookingId) {
        return type + ":" + bookingId;
    }
}
