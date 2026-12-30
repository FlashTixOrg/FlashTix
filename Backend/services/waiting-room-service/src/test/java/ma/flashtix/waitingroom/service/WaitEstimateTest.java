package ma.flashtix.waitingroom.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import ma.flashtix.waitingroom.client.FlashSales;
import ma.flashtix.waitingroom.config.WaitingRoomProperties;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class WaitEstimateTest {

    @SuppressWarnings("unchecked")
    private final WaitingRoomService service = new WaitingRoomService(
            mock(FlashSales.class), mock(StringRedisTemplate.class), mock(RedisScript.class), mock(RedisScript.class),
            new WaitingRoomProperties(50, Duration.ofSeconds(6), Duration.ofMinutes(10), false),
            Clock.systemUTC());

    @Test
    void estimatesBatchesAheadTimesInterval() {
        assertThat(service.estimateWaitSeconds(1)).isEqualTo(6);
        assertThat(service.estimateWaitSeconds(50)).isEqualTo(6);
        assertThat(service.estimateWaitSeconds(51)).isEqualTo(12);
        // Sara, n° 4 532 : 91 lots de 50 × 6 s.
        assertThat(service.estimateWaitSeconds(4532)).isEqualTo(546);
    }

    @Test
    void defaultRateIs500PerMinute() {
        assertThat(new WaitingRoomProperties(50, Duration.ofSeconds(6), Duration.ofMinutes(10), true)
                .admissionsPerMinute()).isEqualTo(500);
    }
}
