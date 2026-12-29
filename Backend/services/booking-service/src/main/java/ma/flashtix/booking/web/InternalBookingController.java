package ma.flashtix.booking.web;

import ma.flashtix.booking.domain.EventSales;
import java.math.BigDecimal;
import java.time.LocalDate;
import ma.flashtix.booking.domain.DailySales;
import java.util.List;
import java.util.stream.Collectors;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.domain.CategorySales;
import ma.flashtix.booking.service.RefundService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Appelé par Catalog uniquement (voir SecurityConfig), jamais par la Gateway. */
@RestController
@RequestMapping("/internal/bookings")
public class InternalBookingController {

    private final RefundService refunds;

    private final BookingRepository bookings;

    public InternalBookingController(RefundService refunds, BookingRepository bookings) {
        this.refunds = refunds;
        this.bookings = bookings;
    }

    public record Sales(Long eventId, long ticketsSold, long reservations, BigDecimal revenue,
                        List<CategorySales> categories, List<DailySales> daily) {
    }

    @PostMapping("/sales/ranking")
    public List<EventSales> ranking(@RequestBody List<Long> ids) {
        return ids.isEmpty() ? List.of() : bookings.salesByEvent(ids);
    }

    @PostMapping("/sales")
    @org.springframework.transaction.annotation.Transactional(readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Sales> sales(@RequestBody List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        var categories = bookings.salesByCategory(ids).stream()
                .collect(Collectors.groupingBy(CategorySales::eventId));
        var daily = bookings.dailySales(ids, LocalDate.now().minusDays(89).atStartOfDay()).stream()
                .collect(Collectors.groupingBy(DailySales::eventId));
        return bookings.salesByEvent(ids).stream()
                .map(sale -> new Sales(sale.eventId(), sale.ticketsSold(), sale.reservations(), sale.revenue(),
                        categories.getOrDefault(sale.eventId(), List.of()), daily.getOrDefault(sale.eventId(), List.of())))
                .toList();
    }

    @PutMapping("/events/{eventId}/cancellation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelEvent(@PathVariable Long eventId) {
        refunds.cancelEvent(eventId);
    }
}
