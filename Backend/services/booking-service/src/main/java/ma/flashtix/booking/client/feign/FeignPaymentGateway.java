package ma.flashtix.booking.client.feign;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import ma.flashtix.booking.client.PaymentGateway;
import ma.flashtix.booking.domain.PaymentOutcome;
import org.springframework.stereotype.Component;

/**
 * Réessayer ne débite pas deux fois : Payment reconnaît la clé d'idempotence. Circuit ouvert, l'appel échoue
 * tout de suite ; BookingService répond alors « Paiement indisponible, réessayez » et la commande reste payable.
 */
@Component
class FeignPaymentGateway implements PaymentGateway {

    private final PaymentClient payment;

    FeignPaymentGateway(PaymentClient payment) {
        this.payment = payment;
    }

    @Override
    @Retry(name = "payment")
    @CircuitBreaker(name = "payment")
    public PaymentOutcome pay(PaymentRequest request) {
        PaymentOutcome outcome = payment.pay(request).outcome();
        if (outcome == null) {
            throw new IllegalStateException("Réponse de Payment sans résultat");
        }
        return outcome;
    }

    /** Sans retry : RefundService redemande lui-même le remboursement. */
    @Override
    @CircuitBreaker(name = "payment")
    public void refund(Long bookingId) {
        payment.refund(bookingId);
    }
}
