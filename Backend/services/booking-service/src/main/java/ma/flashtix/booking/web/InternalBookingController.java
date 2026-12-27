package ma.flashtix.booking.web;

import ma.flashtix.booking.service.RefundService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Appelé par Catalog uniquement (voir SecurityConfig), jamais par la Gateway. */
@RestController
@RequestMapping("/internal/bookings")
public class InternalBookingController {

    private final RefundService refunds;

    public InternalBookingController(RefundService refunds) {
        this.refunds = refunds;
    }

    @PutMapping("/events/{eventId}/cancellation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelEvent(@PathVariable Long eventId) {
        refunds.cancelEvent(eventId);
    }
}
