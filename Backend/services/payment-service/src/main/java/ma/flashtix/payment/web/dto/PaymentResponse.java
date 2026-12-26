package ma.flashtix.payment.web.dto;

import java.math.BigDecimal;
import ma.flashtix.payment.domain.Payment;
import ma.flashtix.payment.domain.PaymentStatus;

/** @param outcome ACCEPTED ou REFUSED, comme PaymentOutcome dans Booking */
public record PaymentResponse(Long paymentId, Long bookingId, String outcome, PaymentStatus status,
                              BigDecimal amount, String reason) {

    public static PaymentResponse of(Payment p) {
        return new PaymentResponse(p.getId(), p.getBookingId(), p.isAccepted() ? "ACCEPTED" : "REFUSED",
                p.getStatus(), p.getAmount(), p.getFailureReason());
    }
}
