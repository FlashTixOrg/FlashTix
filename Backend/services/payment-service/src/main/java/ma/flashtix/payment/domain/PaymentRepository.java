package ma.flashtix.payment.domain;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    /** Verrouillé : un remboursement et une publication simultanés ne s'écrasent pas. */
    @Query(value = "select * from payments where booking_id = ?1 and status <> 'FAILED' for update", nativeQuery = true)
    List<Payment> lockAcceptedByBookingId(Long bookingId);

    /** Prochain message à envoyer, résultat ou remboursement ; une autre instance du service saute la ligne déjà prise. */
    @Query(value = """
            select * from payments where message is not null
              and (published_at is null or (status = 'REFUNDED' and refund_published_at is null))
            order by id limit 1 for update skip locked
            """, nativeQuery = true)
    Optional<Payment> lockNextUnpublished();

    @Modifying
    @Query("""
            update Payment p set p.status = ma.flashtix.payment.domain.PaymentStatus.REFUNDED, p.refundedAt = :now
            where p.status = ma.flashtix.payment.domain.PaymentStatus.SUCCEEDED
              and p.eventId in (select c.eventId from CancelledEvent c)
            """)
    int refundCancelledEvents(LocalDateTime now);
}
