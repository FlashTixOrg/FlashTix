package ma.flashtix.inventory.web;

import ma.flashtix.inventory.domain.Seat;
import ma.flashtix.inventory.domain.SeatRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory")
public class InventoryTestController {

    private final SeatRepository seatRepository;
    private final StringRedisTemplate redisTemplate;

    private final JdbcTemplate db;

    public InventoryTestController(SeatRepository seatRepository, StringRedisTemplate redisTemplate, JdbcTemplate db) {
        this.db = db;
        this.seatRepository = seatRepository;
        this.redisTemplate = redisTemplate;
    }

    // 1. Test Postgres : Insérer une place dans la base
    @PostMapping("/db/test")
    @Transactional
    public Seat testPostgres() {
        db.query("select pg_advisory_xact_lock(?)", rs -> { }, 1L);
        if (Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from seats where event_id=1 and category_code is not null)
                """, Boolean.class))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stock déjà initialisé par Catalog");
        }
        Seat seat = new Seat(1L, "A12", "DISPONIBLE");
        return seatRepository.save(seat);
    }

    // 2. Test Redis : Mettre une clé dans Redis
    @PostMapping("/redis/test")
    public String testRedis() {
        // On stocke une clé "test:redis" avec la valeur "OK" pendant 60 secondes
        redisTemplate.opsForValue().set("test:redis", "OK", 60, java.util.concurrent.TimeUnit.SECONDS);
        return "Clé Redis 'test:redis' créée avec succès !";
    }

    // 3. Test Redis : Lire la clé
    @GetMapping("/redis/test")
    public String getRedisTest() {
        String value = redisTemplate.opsForValue().get("test:redis");
        return value != null ? "Valeur Redis : " + value : "La clé n'existe pas (ou a expiré)";
    }
}