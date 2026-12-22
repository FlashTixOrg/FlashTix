package ma.flashtix.booking.web;

import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/bookings/test")
public class BookingTestController {

    private final BookingRepository repository;

    public BookingTestController(BookingRepository repository) {
        this.repository = repository;
    }

    @PostMapping
    public Booking createTestBooking() {
        return repository.save(new Booking("client-test", "client@test.com", "Client Test", 1L, "Événement test",
                2, List.of(), new BigDecimal("150.00"), LocalDateTime.now()));
    }
}
