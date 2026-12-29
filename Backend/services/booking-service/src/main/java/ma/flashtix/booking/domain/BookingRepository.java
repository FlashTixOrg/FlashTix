package ma.flashtix.booking.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> lockById(Long id);

    /** Mêmes critères que {@link Booking#isOverdue}, à revérifier une fois la ligne verrouillée. */
    @Query("""
            select b.id from Booking b
            where b.status = ma.flashtix.booking.domain.BookingStatus.PENDING and b.expiresAt <= :now
              and b.paymentKey is null
            order by b.expiresAt
            """)
    List<Long> findOverdueIds(LocalDateTime now, Limit limit);

    /** Délai dépassé, paiement commencé, mais Payment n'a pas répondu : on ignore si le client a été débité. */
    @Query("""
            select b.id from Booking b
            where b.status = ma.flashtix.booking.domain.BookingStatus.PENDING and b.expiresAt <= :now
              and b.paymentKey is not null and b.paymentOutcome is null
            order by b.expiresAt
            """)
    List<Long> findUnansweredIds(LocalDateTime now, Limit limit);

    /**
     * Mise à jour directe : la session de la requête peut contenir une copie périmée de la commande
     * si un autre clic a répondu entre-temps. Le premier résultat enregistré est conservé.
     */
    @Modifying
    @Query("update versioned Booking b set b.paymentOutcome = :outcome where b.id = :id and b.paymentOutcome is null")
    void recordPayment(Long id, PaymentOutcome outcome);

    /** Payment a déjà remboursé ces commandes quand l'événement est enregistré comme annulé. */
    @Modifying
    @Query("""
            update versioned Booking b
            set b.status = ma.flashtix.booking.domain.BookingStatus.CANCELLED,
                b.refund = ma.flashtix.booking.domain.RefundStatus.DONE
            where b.status = ma.flashtix.booking.domain.BookingStatus.CONFIRMED
              and b.eventId in (select c.eventId from CancelledEvent c)
            """)
    void closeConfirmedOfCancelledEvents();

    @Query("""
            select b.id from Booking b
            where b.refund = ma.flashtix.booking.domain.RefundStatus.REQUESTED order by b.id
            """)
    List<Long> findIdsToRefund(Limit limit);

    @Modifying
    @Query("update versioned Booking b set b.refund = ma.flashtix.booking.domain.RefundStatus.DONE where b.id = :id")
    void markRefunded(Long id);

    /** Billets déjà payés, encore réservés ou en cours de paiement par ce client pour cet événement. */
    @Query("""
            select coalesce(sum(b.quantity), 0) from Booking b
            where b.clientId = :clientId and b.eventId = :eventId
              and (b.status = ma.flashtix.booking.domain.BookingStatus.CONFIRMED
                   or (b.status = ma.flashtix.booking.domain.BookingStatus.PENDING
                       and (b.expiresAt > :now
                            or (b.paymentKey is not null and (b.paymentOutcome is null
                                or b.paymentOutcome = ma.flashtix.booking.domain.PaymentOutcome.ACCEPTED)))))
            """)
    long countActiveTickets(String clientId, Long eventId, LocalDateTime now);

    @Query("""
            select new ma.flashtix.booking.domain.EventSales(
                b.eventId, sum(b.quantity), count(b), sum(b.totalAmount))
            from Booking b
            where b.eventId in :ids and b.status = ma.flashtix.booking.domain.BookingStatus.CONFIRMED
            group by b.eventId
            """)
    List<EventSales> salesByEvent(Collection<Long> ids);

    @Query("""
            select new ma.flashtix.booking.domain.CategorySales(
                b.eventId, b.categoryCode, max(b.categoryName), sum(b.quantity), sum(b.totalAmount))
            from Booking b
            where b.eventId in :ids and b.status = ma.flashtix.booking.domain.BookingStatus.CONFIRMED
            group by b.eventId, b.categoryCode
            order by sum(b.quantity) desc, b.categoryCode
            """)
    List<CategorySales> salesByCategory(Collection<Long> ids);

    @Query("""
            select new ma.flashtix.booking.domain.DailySales(b.eventId,
                cast(coalesce(b.confirmedAt, b.createdAt) as LocalDate), sum(b.quantity))
            from Booking b
            where b.eventId in :ids and b.status = ma.flashtix.booking.domain.BookingStatus.CONFIRMED
              and coalesce(b.confirmedAt, b.createdAt) >= :since
            group by b.eventId, cast(coalesce(b.confirmedAt, b.createdAt) as LocalDate)
            """)
    List<DailySales> dailySales(Collection<Long> ids, LocalDateTime since);
}
