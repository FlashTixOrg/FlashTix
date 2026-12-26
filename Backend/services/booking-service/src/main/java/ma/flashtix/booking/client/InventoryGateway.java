package ma.flashtix.booking.client;

import java.util.List;

/** Ce dont Booking a besoin chez Inventory. Les verrous sont enregistrés par bookingId. */
public interface InventoryGateway {

    /**
     * Verrouille les places pendant 5 minutes, tout ou rien.
     *
     * @param seats places numérotées, ou liste vide en admission générale
     * @return false si au moins une place est déjà prise
     */
    boolean hold(Long bookingId, Long eventId, int quantity, List<String> seats);

    /** Libère les places d'une commande. Sans effet si rien n'est verrouillé. */
    void release(Long bookingId);
}
