package ma.flashtix.inventory.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface SeatRepository extends JpaRepository<Seat, Long> {
    
    // Trouver toutes les places d'un événement
    List<Seat> findByEventId(Long eventId);
    
    // Trouver une place spécifique (ex: A12 de l'événement 1)
    Optional<Seat> findByEventIdAndSeatNumber(Long eventId, String seatNumber);
}