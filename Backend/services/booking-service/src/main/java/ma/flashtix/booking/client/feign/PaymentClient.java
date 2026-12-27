package ma.flashtix.booking.client.feign;

import ma.flashtix.booking.client.PaymentGateway.PaymentRequest;
import ma.flashtix.booking.domain.PaymentOutcome;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "payment-service", configuration = ServiceTokenInterceptor.class)
interface PaymentClient {

    record PaymentResult(Long paymentId, PaymentOutcome outcome) {
    }

    @PostMapping("/internal/payments")
    PaymentResult pay(@RequestBody PaymentRequest request);

    @PutMapping("/internal/payments/bookings/{bookingId}/refund")
    void refund(@PathVariable("bookingId") Long bookingId);
}
