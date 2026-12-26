package ma.flashtix.notification.messaging.event;

import java.math.BigDecimal;

/** Un billet de la commande. Seul {@code ticketId} est indispensable. */
public record TicketInfo(String ticketId, String seat, String category, BigDecimal price) {
}
