package ma.flashtix.payment.domain;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CancelledEventRepository extends JpaRepository<CancelledEvent, Long> {
}
