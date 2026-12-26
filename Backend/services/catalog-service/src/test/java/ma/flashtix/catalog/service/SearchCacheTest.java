package ma.flashtix.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import ma.flashtix.catalog.domain.Event;
import ma.flashtix.catalog.domain.EventCategory;
import ma.flashtix.catalog.domain.EventRepository;
import ma.flashtix.catalog.domain.TicketCategory;
import ma.flashtix.catalog.web.dto.EventPage;
import ma.flashtix.catalog.web.dto.SearchFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Cache contre un vrai Redis (Testcontainers). Ignoré si Docker n'est pas disponible. */
@SpringBootTest(properties = {"spring.cache.type=redis", "spring.data.redis.timeout=1s"})
@Testcontainers(disabledWithoutDocker = true)
class SearchCacheTest {

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7")).withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry properties) {
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired EventSearch search;
    @Autowired StringRedisTemplate redisTemplate;
    @MockBean EventRepository events;

    @Test
    void cachesFor60SecondsAndSurvivesARedisOutage() {
        Event event = new Event("org1");
        event.describe("Concert", null, EventCategory.CONCERT, "Tanger", "Stade", LocalDateTime.of(2030, 6, 20, 20, 0),
                LocalDateTime.of(2030, 6, 1, 20, 0), true,
                List.of(new TicketCategory("GA", "Unique", new BigDecimal("150.00"), 10)));
        when(events.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(event)));
        SearchFilter tanger = new SearchFilter(" Tanger ", null, null, null, null, null, null);

        EventPage first = search.search(tanger);
        assertThat(search.search(new SearchFilter("tanger", null, null, null, null, null, 0))).isEqualTo(first);
        verifyQueries(1);
        String key = redisTemplate.keys("catalog:*").iterator().next();
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 60L);

        search.refresh();
        search.search(tanger);
        verifyQueries(2);

        redis.stop();
        assertThat(search.search(tanger)).isEqualTo(first);
        search.refresh();
        verifyQueries(3);
    }

    private void verifyQueries(int count) {
        verify(events, times(count)).findAll(any(Specification.class), any(Pageable.class));
    }
}
