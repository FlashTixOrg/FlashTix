package ma.flashtix.notification.web;

import ma.flashtix.notification.service.NotificationService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InternalTicketQrController {

    private final NotificationService notifications;

    public InternalTicketQrController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping(value = "/internal/tickets/{bookingId}/{eventId}/{number}/qr", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> ticketQr(@PathVariable long bookingId, @PathVariable long eventId,
                                           @PathVariable int number) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notifications.ticketQr(bookingId + "-" + number, bookingId, eventId));
    }
}
