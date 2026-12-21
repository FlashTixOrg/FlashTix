package ma.flashtix.notification.messaging.event;

import java.time.LocalDateTime;
import java.util.List;

/** Message du topic {@code hold.expired}. Indispensables : {@code bookingId}, {@code clientEmail}. */
public record HoldExpiredEvent(
        Long bookingId,
        String clientId,
        String clientEmail,
        String clientName,
        Long eventId,
        String eventTitle,
        List<String> seats,
        LocalDateTime expiredAt) {
}
