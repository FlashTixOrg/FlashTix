package ma.flashtix.booking.client.feign;

import feign.FeignException;
import java.util.List;
import ma.flashtix.booking.client.InventoryGateway;
import ma.flashtix.booking.client.feign.InventoryClient.HoldRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class FeignInventoryGateway implements InventoryGateway {

    private final InventoryClient inventory;

    FeignInventoryGateway(InventoryClient inventory) {
        this.inventory = inventory;
    }

    @Override
    public boolean hold(Long bookingId, Long eventId, int quantity, List<String> seats, String category) {
        try {
            inventory.hold(bookingId, new HoldRequest(eventId, quantity, seats, category));
            return true;
        } catch (FeignException.Conflict e) {
            return false;
        } catch (FeignException.BadRequest e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sélection de places invalide", e);
        } catch (RuntimeException e) { // service ou Keycloak en panne
            // Si le verrou a quand même été posé, il expire tout seul au bout de 5 minutes
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Réservation indisponible, réessayez", e);
        }
    }

    @Override
    public boolean keepForPayment(Long bookingId) {
        try {
            inventory.keepForPayment(bookingId);
            return true;
        } catch (FeignException.Conflict e) {
            return false;
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Paiement indisponible, réessayez", e);
        }
    }

    @Override
    public void release(Long bookingId) {
        inventory.release(bookingId);
    }
}
