package ma.flashtix.catalog.web;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/events")
public class EventController {

    @GetMapping("/{id}")
    public Map<String, Object> getEvent(@PathVariable Long id) {
        return Map.of("id", id, "title", "Concert Saad Lamjarred", "price", 300);
    }
}