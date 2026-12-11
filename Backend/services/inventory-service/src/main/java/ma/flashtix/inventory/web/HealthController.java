package ma.flashtix.inventory.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
public class HealthController {

    @GetMapping("/ping")
    public String ping() {
        return "Inventory Service is UP and running!";
    }
}