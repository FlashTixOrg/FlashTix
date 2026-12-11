package ma.flashtix.notification.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class HealthController {
    @GetMapping("/ping")
    public String ping() {
        return "Notification Service is UP!";
    }
}