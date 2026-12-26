package ma.flashtix.waitingroom.config;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
public class SchedulingConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Le planificateur d'admission ne tourne que si waiting-room.admission-enabled=true. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "waiting-room.admission-enabled", havingValue = "true", matchIfMissing = true)
    static class EnableSchedulingWhenAdmissionEnabled {
    }
}
