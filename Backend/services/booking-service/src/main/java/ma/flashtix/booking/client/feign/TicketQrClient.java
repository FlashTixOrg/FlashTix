package ma.flashtix.booking.client.feign;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "notification-service", configuration = ServiceTokenInterceptor.class)
public interface TicketQrClient {

    @GetMapping(value = "/internal/tickets/{bookingId}/{eventId}/{number}/qr", produces = MediaType.IMAGE_PNG_VALUE)
    byte[] ticketQr(@PathVariable("bookingId") long bookingId, @PathVariable("eventId") long eventId,
                    @PathVariable("number") int number);
}
