package ma.flashtix.catalog.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import ma.flashtix.catalog.service.EventSearch;
import ma.flashtix.catalog.web.dto.EventPage;
import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    @Bean
    public RedisCacheManagerBuilderCustomizer searchCache(ObjectMapper json) {
        return builder -> builder.withCacheConfiguration(EventSearch.CACHE, RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith("catalog:")
                .entryTtl(Duration.ofSeconds(60))
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new Jackson2JsonRedisSerializer<>(json, EventPage.class))));
    }

    /** Redis arrêté : le catalogue reste consultable, directement depuis PostgreSQL. */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler();
    }
}
