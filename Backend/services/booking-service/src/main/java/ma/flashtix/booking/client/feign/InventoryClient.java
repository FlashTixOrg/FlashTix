package ma.flashtix.booking.client.feign;

import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "inventory-service", configuration = ServiceTokenInterceptor.class)
interface InventoryClient {

    /**
     * Sans {@code clientEmail}, volontairement : Booking publie déjà {@code hold.expired} avec tous les détails.
     * Notification ignore ainsi le message d'Inventory et le client reçoit un seul email, complet.
     */
    record HoldRequest(Long eventId, int quantity, List<String> seats, String category) {
    }

    @PutMapping("/internal/inventory/holds/{bookingId}")
    void hold(@PathVariable("bookingId") Long bookingId, @RequestBody HoldRequest request);

    @PutMapping("/internal/inventory/holds/{bookingId}/payment")
    void keepForPayment(@PathVariable("bookingId") Long bookingId);

    @DeleteMapping("/internal/inventory/holds/{bookingId}")
    void release(@PathVariable("bookingId") Long bookingId);
}
