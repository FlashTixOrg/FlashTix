package ma.flashtix.payment.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
public class HealthController {
    @GetMapping("/ping")
    public String ping() {
        return "Payment Service is UP!";
    }
}