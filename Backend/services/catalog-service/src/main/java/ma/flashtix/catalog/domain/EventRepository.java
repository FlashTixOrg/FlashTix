package ma.flashtix.catalog.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface EventRepository extends JpaRepository<Event, Long>, JpaSpecificationExecutor<Event> {

    /** Deux changements de statut simultanés passent l'un après l'autre. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Event e where e.id = :id")
    Optional<Event> lockById(Long id);

    @Query("select e.id from Event e where e.organizerId = :organizerId")
    List<Long> findIdsByOrganizerId(String organizerId);

    List<Event> findByOrganizerIdOrderByEventDate(String organizerId);

    @Query("""
            select e from Event e
            where e.status = ma.flashtix.catalog.domain.EventStatus.VENTES_OUVERTES
              and e.eventDate > :now
              and exists (select 1 from Event candidate join candidate.ticketCategories t
                          where candidate.id = e.id and t.available > 0)
            """)
    List<Event> findAvailableForHero(LocalDateTime now);

    List<Event> findByStatusOrderBySalesOpenAt(EventStatus status);

    @Query("select e.id from Event e where e.status in :statuses")
    List<Long> findIdsByStatusIn(Collection<EventStatus> statuses);

    @Query("select e.id from Event e where e.refundPending = true")
    List<Long> findIdsToRefund();

    @Modifying
    @Query("""
            update versioned Event e set e.status = ma.flashtix.catalog.domain.EventStatus.VENTES_OUVERTES
            where e.status = ma.flashtix.catalog.domain.EventStatus.PUBLIE and e.salesOpenAt <= :now
            """)
    int openSales(LocalDateTime now);

    @Modifying
    @Query("""
            update versioned Event e set e.status = ma.flashtix.catalog.domain.EventStatus.TERMINE
            where e.status in :active and e.eventDate <= :startedBefore
            """)
    int close(Collection<EventStatus> active, LocalDateTime startedBefore);
}
