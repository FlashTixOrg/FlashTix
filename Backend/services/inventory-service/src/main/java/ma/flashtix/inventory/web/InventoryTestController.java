package ma.flashtix.inventory.web;

import ma.flashtix.inventory.domain.Seat;
import ma.flashtix.inventory.domain.SeatRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory")
public class InventoryTestController {

    private final SeatRepository seatRepository;
    private final StringRedisTemplate redisTemplate;

    public InventoryTestController(SeatRepository seatRepository, StringRedisTemplate redisTemplate) {
        this.seatRepository = seatRepository;
        this.redisTemplate = redisTemplate;
    }

    // 1. Test Postgres : Insérer une place dans la base
    @PostMapping("/db/test")
    public Seat testPostgres() {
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