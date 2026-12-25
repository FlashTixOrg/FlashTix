package ma.flashtix.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

@DataJpaTest
class BookingRepositoryTest {

    @Autowired
    private BookingRepository repository;
    @Autowired
    private TestEntityManager em;

    @Test
    void idIsKnownBeforeInsertAndBookingIsReloadedIntact() {
        Booking saved = repository.save(new Booking("sub-1", "sara@test.com", "Sara",
                new EventSnapshot(7L, "Concert", null, "Tanger", new BigDecimal("150.50")), 2, List.of("A13", "A12"),
                LocalDateTime.of(2026, 12, 22, 20, 0)));

        assertThat(saved.getId()).isNotNull();
        assertThat(rowCount()).isZero(); // id attribué, aucune ligne encore écrite

        em.flush();
        em.clear();
        assertThat(rowCount()).isEqualTo(1);

        Booking found = repository.findById(saved.getId()).orElseThrow();
        assertThat(found.getSeats()).containsExactly("A13", "A12");
        assertThat(found.getStatus()).isEqualTo(BookingStatus.PENDING);
        assertThat(found.getTotalAmount()).isEqualByComparingTo("301.00");
        assertThat(found.getExpiresAt()).isEqualTo(LocalDateTime.of(2026, 12, 22, 20, 5));
    }

    /** Requête JDBC directe : une requête JPA déclencherait un flush. */
    private int rowCount() {
        return em.getEntityManager().unwrap(org.hibernate.Session.class).doReturningWork(c -> {
            try (var rs = c.createStatement().executeQuery("select count(*) from bookings")) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }
}
