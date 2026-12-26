package ma.flashtix.booking.web;

import java.util.List;
import java.util.Map;
import ma.flashtix.booking.client.CatalogClient;
import ma.flashtix.booking.service.BookingService;
import ma.flashtix.booking.service.Client;
import ma.flashtix.booking.web.dto.BookingResponse;
import ma.flashtix.booking.web.dto.CreateBookingRequest;
import ma.flashtix.booking.web.dto.PaymentResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final CatalogClient catalogClient;
    private final BookingService bookingService;

    public BookingController(CatalogClient catalogClient, BookingService bookingService) {
        this.catalogClient = catalogClient;
        this.bookingService = bookingService;
    }

    @GetMapping("/event/{id}")
    public Map<String, Object> getEventForBooking(@PathVariable Long id) {
        return catalogClient.getEvent(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BookingResponse create(@RequestBody CreateBookingRequest request, @AuthenticationPrincipal Jwt jwt) {
        return bookingService.create(client(jwt), request);
    }

    @GetMapping("/me")
    public List<BookingResponse> mine(@AuthenticationPrincipal Jwt jwt) {
        return bookingService.findMine(client(jwt));
    }

    @GetMapping("/{id}")
    public BookingResponse one(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return bookingService.findOne(client(jwt), id);
    }

    @PostMapping("/{id}/cancel")
    public BookingResponse cancel(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return bookingService.cancel(client(jwt), id);
    }

    /** Le front génère une clé (UUID) par commande et la renvoie telle quelle à chaque essai. */
    @PostMapping("/{id}/pay")
    public PaymentResponse pay(@PathVariable Long id, @RequestHeader("Idempotency-Key") String idempotencyKey,
                               @AuthenticationPrincipal Jwt jwt) {
        return bookingService.pay(client(jwt), id, idempotencyKey);
    }

    private static Client client(Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return new Client(jwt.getSubject(), jwt.getClaimAsString("email"),
                name != null ? name : jwt.getClaimAsString("preferred_username"));
    }
}
