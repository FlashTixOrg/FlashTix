package ma.flashtix.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BookingTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 20, 0);

    private static Booking booking(int quantity, List<String> seats) {
        return new Booking("sub-1", "sara@test.com", "Sara",
                new EventSnapshot(7L, "Concert", NOW.plusDays(1), "Tanger", new BigDecimal("150.50")), quantity, seats, NOW);
    }

    @Test
    void newBookingIsPendingWithTotalAndFiveMinuteExpiry() {
        Booking b = booking(2, List.of("A12", "A13"));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(b.getTotalAmount()).isEqualByComparingTo("301.00");
        assertThat(b.getExpiresAt()).isEqualTo(NOW.plusMinutes(5));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 5})
    void rejectsQuantityOutsideOneToFour(int quantity) {
        assertThatThrownBy(() -> booking(quantity, List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 4})
    void acceptsQuantityLimits(int quantity) {
        assertThat(booking(quantity, List.of()).getQuantity()).isEqualTo(quantity);
    }

    @Test
    void rejectsSeatsNotMatchingQuantityOrDuplicated() {
        assertThatThrownBy(() -> booking(2, List.of("A12"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> booking(2, List.of("A12", "A12"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void isPayableUntilThirtySecondsBeforeExpiry() {
        Booking b = booking(1, List.of());
        assertThat(b.isPayable(b.getExpiresAt().minusSeconds(30))).isTrue();
        assertThat(b.isPayable(b.getExpiresAt().minusSeconds(29))).isFalse();
        assertThat(b.isPayable(b.getExpiresAt().plusSeconds(1))).isFalse();

        b.cancel();
        assertThat(b.isPayable(NOW)).isFalse();
    }

    @Test
    void ticketIsUsableOnlyWhenPaidAndEventIsNotOver() {
        Booking b = booking(1, List.of());
        Duration validity = Duration.ofHours(4);
        assertThat(b.isTicketUsable(NOW, validity)).isFalse(); // pas encore payée

        b.confirm();
        LocalDateTime end = b.getEventDate().plusHours(4);
        assertThat(b.isTicketUsable(end.minusSeconds(1), validity)).isTrue();
        assertThat(b.isTicketUsable(end, validity)).isFalse();
        assertThat(b.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void onlyPendingBookingsChangeStatus() {
        Booking confirmed = booking(1, List.of());
        assertThat(confirmed.confirm()).isTrue();
        assertThat(confirmed.confirm()).isFalse();
        assertThat(confirmed.cancel()).isFalse();
        assertThat(confirmed.expire()).isFalse();
        assertThat(confirmed.getStatus()).isEqualTo(BookingStatus.CONFIRMED);

        Booking expired = booking(1, List.of());
        assertThat(expired.expire()).isTrue();
        assertThat(expired.confirm()).isFalse();
        assertThat(expired.getStatus()).isEqualTo(BookingStatus.EXPIRED);

        Booking cancelled = booking(1, List.of());
        assertThat(cancelled.cancel()).isTrue();
        assertThat(cancelled.confirm()).isFalse();
        assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    }
}
