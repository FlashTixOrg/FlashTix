package ma.flashtix.payment.web;

import ma.flashtix.payment.domain.Payment;
import ma.flashtix.payment.domain.PaymentRepository;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/payments")
public class PaymentTestController {

    private final PaymentRepository repository;

    public PaymentTestController(PaymentRepository repository) {
        this.repository = repository;
    }

    @PostMapping("/test")
    public Payment createTestPayment() {
        Payment p = new Payment();
        p.setBookingId(1L);
        p.setAmount(300.0);
        p.setStatus("SUCCESS");
        p.setIdempotencyKey("unique-key-" + System.currentTimeMillis());
        p.setCreatedAt(LocalDateTime.now());
        return repository.save(p);
    }

    @GetMapping
    public List<Payment> getAllPayments() {
        return repository.findAll();
    }
}