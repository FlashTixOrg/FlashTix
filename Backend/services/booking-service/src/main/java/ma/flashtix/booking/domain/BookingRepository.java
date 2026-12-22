package ma.flashtix.booking.domain;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @EntityGraph(attributePaths = "seats")
    List<Booking> findByClientIdOrderByCreatedAtDesc(String clientId);

    /** Contrôle de propriété : vide si la commande appartient à un autre client. */
    @EntityGraph(attributePaths = "seats")
    Optional<Booking> findByIdAndClientId(Long id, String clientId);

    /** Billets déjà payés ou encore réservés par ce client pour cet événement. */
    @Query("""
            select coalesce(sum(b.quantity), 0) from Booking b
            where b.clientId = :clientId and b.eventId = :eventId
              and (b.status = ma.flashtix.booking.domain.BookingStatus.CONFIRMED
                   or (b.status = ma.flashtix.booking.domain.BookingStatus.PENDING and b.expiresAt > :now))
            """)
    long countActiveTickets(String clientId, Long eventId, LocalDateTime now);
}
