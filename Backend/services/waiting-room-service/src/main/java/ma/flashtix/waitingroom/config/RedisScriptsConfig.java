package ma.flashtix.waitingroom.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Scripts Lua exécutés de façon atomique par Redis : aucune autre commande ne
 * s'intercale, même avec plusieurs instances du service.
 */
@Configuration
public class RedisScriptsConfig {

    @Bean
    @SuppressWarnings("rawtypes")
    public RedisScript<List> joinQueueScript() {
        return RedisScript.of(new ClassPathResource("scripts/join-queue.lua"), List.class);
    }

    @Bean
    @SuppressWarnings("rawtypes")
    public RedisScript<List> admitBatchScript() {
        return RedisScript.of(new ClassPathResource("scripts/admit-batch.lua"), List.class);
    }
}
