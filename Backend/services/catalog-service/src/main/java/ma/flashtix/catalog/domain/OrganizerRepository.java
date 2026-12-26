package ma.flashtix.catalog.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizerRepository extends JpaRepository<Organizer, String> {

    List<Organizer> findByStatusOrderByCompanyName(OrganizerStatus status);

    boolean existsByIdAndStatus(String id, OrganizerStatus status);
}
