package ma.flashtix.payment.web;

import jakarta.validation.Valid;
import ma.flashtix.payment.service.PaymentService;
import ma.flashtix.payment.web.dto.PaymentRequest;
import ma.flashtix.payment.web.dto.PaymentResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Appelé par Booking et Catalog uniquement (voir SecurityConfig), jamais par la Gateway. */
@RestController
@RequestMapping("/internal/payments")
public class PaymentController {

    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    /** 200 que le paiement soit accepté ou refusé : un refus est une réponse définitive, pas une panne. */
    @PostMapping
    public PaymentResponse pay(@Valid @RequestBody PaymentRequest request) {
        return payments.pay(request);
    }

    @PutMapping("/bookings/{bookingId}/refund")
    public PaymentResponse refund(@PathVariable Long bookingId) {
        return payments.refund(bookingId);
    }

    @PutMapping("/events/{eventId}/cancellation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelEvent(@PathVariable Long eventId) {
        payments.cancelEvent(eventId);
    }
}
