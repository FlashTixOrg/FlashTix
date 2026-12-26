package ma.flashtix.inventory.service;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AvailabilityService {
    public record Category(String code, long capacity, long available) {}
    public record Availability(long eventId, long available, List<Category> categories) {}

    private final JdbcTemplate db;

    public AvailabilityService(JdbcTemplate db) { this.db = db; }

    // Un siège logique par numéro, y compris sur les anciens jeux de données.
    private static final String STOCK = """
            with seats_per_number as (
              select seat_number, coalesce(max(category_code),'GENERAL') as category,
                     bool_and(status = 'DISPONIBLE') as bookable
              from seats where event_id=? group by seat_number
            ), held as (
              select distinct n.seat_number from inventory_holds h
              join inventory_hold_seats n on n.booking_id=h.booking_id
              where h.event_id=? and not h.released and h.expires_at > statement_timestamp()
            )
            """;
    private static final String FREE = "s.bookable and h.seat_number is null";
    private static final String FROM = " from seats_per_number s left join held h using(seat_number) ";

    public Availability read(long eventId) {
        var categories = db.query(STOCK + "select category,count(*),count(*) filter (where " + FREE + ")"
                        + FROM + "group by category order by category",
                (rs, i) -> new Category(rs.getString(1), rs.getLong(2), rs.getLong(3)), eventId, eventId);
        if (categories.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock introuvable");
        return new Availability(eventId, categories.stream().mapToLong(Category::available).sum(), categories);
    }

    // L'appelant détient le verrou transactionnel de l'événement.
    public void refresh(long eventId) {
        boolean full = db.queryForObject(STOCK + "select not exists(select 1" + FROM + "where " + FREE + ")",
                Boolean.class, eventId, eventId);
        record(eventId, full);
    }

    public void record(long eventId, boolean full) {
        db.update("""
                insert into inventory_stock_transitions(event_id,is_full,published)
                select ?,?,false where (select is_full from inventory_stock_transitions
                    where event_id=? order by revision desc limit 1) is distinct from ?
                """, eventId, full, eventId, full);
    }

    @Transactional
    public void initializeLegacyStocks() {
        var ids = db.queryForList("""
                select distinct s.event_id from seats s where not exists (
                  select 1 from inventory_stock_transitions t where t.event_id=s.event_id)
                order by s.event_id limit 100
                """, Long.class);
        for (long id : ids) {
            db.query("select pg_advisory_xact_lock(?)", rs -> { }, id);
            refresh(id);
        }
    }
}
