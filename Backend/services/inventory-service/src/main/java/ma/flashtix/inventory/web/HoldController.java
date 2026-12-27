package ma.flashtix.inventory.web;

import java.util.List;
import ma.flashtix.inventory.service.InventoryService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/inventory/holds")
public class HoldController {
    private final InventoryService inventory;

    public HoldController(InventoryService inventory) {
        this.inventory = inventory;
    }

    public record HoldRequest(long eventId, int quantity, List<String> seats, String clientEmail, String category) {}

    @PutMapping("/{bookingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hold(@PathVariable long bookingId, @RequestBody HoldRequest request) {
        inventory.hold(bookingId, request.eventId(), request.quantity(),
                request.seats() == null ? List.of() : request.seats(), request.clientEmail(), request.category());
    }

    @PutMapping("/{bookingId}/payment")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void keepForPayment(@PathVariable long bookingId) {
        inventory.keepForPayment(bookingId);
    }

    @DeleteMapping("/{bookingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@PathVariable long bookingId) {
        inventory.release(bookingId);
    }
}
