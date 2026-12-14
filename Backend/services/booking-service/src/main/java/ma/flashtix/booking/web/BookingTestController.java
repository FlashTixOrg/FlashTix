package ma.flashtix.booking.web;

import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/bookings/test")
public class BookingTestController {

    private final BookingRepository repository;

    public BookingTestController(BookingRepository repository) {
        this.repository = repository;
    }

    @PostMapping
    public Booking createTestBooking() {
        Booking b = new Booking();
        b.setEventId(1L);
        b.setClientEmail("client@test.com");
        b.setQuantity(2);
        b.setStatus("PENDING");
        b.setCreatedAt(LocalDateTime.now());
        return repository.save(b);
    }
}