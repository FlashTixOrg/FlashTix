package ma.flashtix.inventory.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StockService {
    public record Category(String code, int capacity, List<String> seats) {}
    public record StockPlan(Integer capacity, List<Category> categories) {}

    private final JdbcTemplate db;

    private final AvailabilityService availability;

    public StockService(JdbcTemplate db, AvailabilityService availability) {
        this.db = db;
        this.availability = availability;
    }

    @Transactional
    public void initialize(long eventId, StockPlan plan) {
        if (eventId <= 0) throw invalid("Identifiant d’événement invalide");
        List<Category> categories = plan.categories();
        if (plan.capacity() != null) {
            if (categories != null) throw invalid("Fournir la capacité ou les catégories");
            categories = List.of(new Category("GENERAL", plan.capacity(), List.of()));
        }
        if (categories == null || categories.isEmpty()) throw invalid("Le plan de stock est vide");

        // Même verrou d’événement que les réservations et les paiements.
        db.query("select pg_advisory_xact_lock(?)", rs -> { }, eventId);
        Map<String, String> existing = new HashMap<>();
        db.query("select seat_number, category_code from seats where event_id=?", rs -> {
            existing.put(rs.getString(1), rs.getString(2));
        }, eventId);
        boolean initialized = existing.values().stream().anyMatch(code -> code != null);
        var codes = new HashSet<String>();
        var numbers = new HashSet<String>();
        var inserts = new ArrayList<Object[]>(1000);
        for (Category category : categories) {
            if (category == null || category.code() == null || !category.code().matches("[A-Za-z0-9_-]{1,64}")
                    || !codes.add(category.code())) throw invalid("Code de catégorie invalide ou répété");
            if (category.capacity() < 1 || category.capacity() > 100000) throw invalid("Capacité de catégorie invalide");
            List<String> seats = category.seats();
            boolean numbered = seats != null && !seats.isEmpty();
            if (numbered && seats.size() != category.capacity()) throw invalid("Le plan numéroté doit couvrir la capacité");
            for (int i = 0; i < category.capacity(); i++) {
                String number = numbered ? seats.get(i) : "@ga:" + category.code() + ":" + (i + 1);
                if (number == null || number.isBlank() || number.length() > 255 || (numbered && number.startsWith("@ga:"))
                        || !numbers.add(number)) throw invalid("Numéro de place invalide ou répété");
                if (existing.containsKey(number)) {
                    String previous = existing.remove(number);
                    if (previous == null) {
                        // Rattacher une ancienne place sans modifier son état ou son verrou.
                        db.update("update seats set category_code=? where event_id=? and seat_number=?",
                                category.code(), eventId, number);
                    } else if (!previous.equals(category.code())) throw incompatible();
                } else {
                    if (initialized) throw incompatible();
                    inserts.add(new Object[]{eventId, number, category.code()});
                    if (inserts.size() == 1000) flush(inserts);
                }
            }
        }
        if (!existing.isEmpty()) throw incompatible();
        flush(inserts);
        availability.refresh(eventId);
    }

    private void flush(List<Object[]> inserts) {
        if (!inserts.isEmpty()) {
            db.batchUpdate("insert into seats(event_id,seat_number,status,category_code) values (?,?,'DISPONIBLE',?)", inserts);
            inserts.clear();
        }
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException incompatible() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Plan incompatible avec le stock existant");
    }
}
