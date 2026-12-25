package ma.flashtix.booking.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @EntityGraph(attributePaths = "seats")
    List<Booking> findByClientIdOrderByCreatedAtDesc(String clientId);

    /** Contrôle de propriété : vide si la commande appartient à un autre client. */
    @EntityGraph(attributePaths = "seats")
    Optional<Booking> findByIdAndClientId(Long id, String clientId);

    /** Verrouille la ligne : deux clics simultanés sur « Payer » passent l'un après l'autre. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id and b.clientId = :clientId")
    Optional<Booking> lockByIdAndClientId(Long id, String clientId);

    /**
     * Mise à jour directe : la session de la requête peut contenir une copie périmée de la commande
     * si un autre clic a répondu entre-temps. Le premier résultat enregistré est conservé.
     */
    @Modifying
    @Query("update versioned Booking b set b.paymentOutcome = :outcome where b.id = :id and b.paymentOutcome is null")
    void recordPayment(Long id, PaymentOutcome outcome);

    /** Billets déjà payés ou encore réservés par ce client pour cet événement. */
    @Query("""
            select coalesce(sum(b.quantity), 0) from Booking b
            where b.clientId = :clientId and b.eventId = :eventId
              and (b.status = ma.flashtix.booking.domain.BookingStatus.CONFIRMED
                   or (b.status = ma.flashtix.booking.domain.BookingStatus.PENDING and b.expiresAt > :now))
            """)
    long countActiveTickets(String clientId, Long eventId, LocalDateTime now);
}
