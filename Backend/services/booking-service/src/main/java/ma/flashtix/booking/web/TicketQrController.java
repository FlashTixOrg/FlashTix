package ma.flashtix.booking.web;

import feign.FeignException;
import ma.flashtix.booking.client.feign.TicketQrClient;
import ma.flashtix.booking.domain.BookingStatus;
import ma.flashtix.booking.service.BookingService;
import ma.flashtix.booking.web.dto.BookingResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class TicketQrController {

    private final BookingService bookings;
    private final TicketQrClient notifications;

    public TicketQrController(BookingService bookings, TicketQrClient notifications) {
        this.bookings = bookings;
        this.notifications = notifications;
    }

    @GetMapping(value = "/api/bookings/{id}/tickets/{number}/qr", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> ticketQr(@PathVariable long id, @PathVariable int number,
                                           @AuthenticationPrincipal Jwt jwt) {
        BookingResponse booking = bookings.findOne(BookingController.client(jwt), id);
        if (number < 1 || number > booking.quantity()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Billet introuvable");
        }
        if (booking.status() != BookingStatus.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La réservation doit être confirmée");
        }

        try {
            byte[] qr = notifications.ticketQr(booking.id(), booking.eventId(), number);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(qr);
        } catch (FeignException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "QR code indisponible", e);
        }
    }
}
