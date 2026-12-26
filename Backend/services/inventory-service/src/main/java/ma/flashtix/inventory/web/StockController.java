package ma.flashtix.inventory.web;

import ma.flashtix.inventory.service.StockService;
import ma.flashtix.inventory.service.AvailabilityService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/inventory/events")
public class StockController {
    private final StockService stock;

    private final AvailabilityService availability;

    public StockController(StockService stock, AvailabilityService availability) {
        this.stock = stock;
        this.availability = availability;
    }

    @GetMapping("/{eventId}/availability")
    public AvailabilityService.Availability availability(@PathVariable long eventId) {
        return availability.read(eventId);
    }

    @PutMapping("/{eventId}/stock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void initialize(@PathVariable long eventId, @RequestBody StockService.StockPlan plan) {
        stock.initialize(eventId, plan);
    }
}
