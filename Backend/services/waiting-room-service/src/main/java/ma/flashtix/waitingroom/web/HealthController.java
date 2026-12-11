package ma.flashtix.waitingroom.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/queue")
public class HealthController {
    @GetMapping("/ping")
    public String ping() {
        return "Waiting-Room Service is UP!";
    }
}