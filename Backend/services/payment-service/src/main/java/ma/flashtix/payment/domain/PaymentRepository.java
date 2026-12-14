package ma.flashtix.payment.domain;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    // Méthode pour trouver un paiement par sa clé d'idempotence
    Payment findByIdempotencyKey(String idempotencyKey);
}