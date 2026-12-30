package ma.flashtix.waitingroom.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import ma.flashtix.waitingroom.client.FlashSales;
import ma.flashtix.waitingroom.web.dto.QueueStatusResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Tests contre un vrai Redis (Testcontainers). Ignorés si Docker n'est pas disponible. */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:0/unused",
        "waiting-room.admission-enabled=false",
        "waiting-room.batch-size=3",
        "waiting-room.admission-interval=PT1S"
})
@Testcontainers(disabledWithoutDocker = true)
class WaitingRoomServiceTest {

    @Container
    @ServiceConnection
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7")).withExposedPorts(6379);

    @MockBean
    FlashSales flashSales;

    @Autowired
    WaitingRoomService waitingRoom;

    @Autowired
    StringRedisTemplate redisTemplate;

    @BeforeEach
    void flush() {
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void joinIsIdempotentAndKeepsArrivalOrder() {
        assertThat(waitingRoom.join(1, "ahmed").position()).isEqualTo(1);
        assertThat(waitingRoom.join(1, "sara").position()).isEqualTo(2);

        QueueStatusResponse again = waitingRoom.join(1, "ahmed");
        assertThat(again.position()).isEqualTo(1);
        assertThat(again.newlyJoined()).isFalse();
        assertThat(waitingRoom.stats(1).waiting()).isEqualTo(2);
    }

    @Test
    void refusedSalesHaveNoQueue() {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT)).when(flashSales).requireOpen(8);

        assertThatThrownBy(() -> waitingRoom.join(8, "sara")).isInstanceOf(ResponseStatusException.class);
        assertThat(waitingRoom.status(8, "sara").state()).isEqualTo(QueueState.NOT_IN_QUEUE);
        assertThat(waitingRoom.stats(8).waiting()).isZero();
    }

    @Test
    void queuesAreIndependentPerEvent() {
        waitingRoom.join(1, "ahmed");
        assertThat(waitingRoom.join(2, "sara").position()).isEqualTo(1);
    }

    @Test
    void admitsOneBatchPerIntervalInArrivalOrder() {
        IntStream.rangeClosed(1, 5).forEach(i -> waitingRoom.join(7, "c" + i));

        assertThat(waitingRoom.admitBatch(7)).isEqualTo(3);
        // Second passage dans le même intervalle : rien (verrou d'intervalle).
        assertThat(waitingRoom.admitBatch(7)).isZero();

        assertThat(waitingRoom.status(7, "c1").state()).isEqualTo(QueueState.ADMITTED);
        assertThat(waitingRoom.status(7, "c3").state()).isEqualTo(QueueState.ADMITTED);
        QueueStatusResponse c4 = waitingRoom.status(7, "c4");
        assertThat(c4.state()).isEqualTo(QueueState.WAITING);
        assertThat(c4.position()).isEqualTo(1);
    }

    @Test
    void tokenIsValidOnlyForItsOwnerAndEvent() {
        waitingRoom.join(3, "sara");
        waitingRoom.admitBatch(3);
        String token = waitingRoom.status(3, "sara").entryToken();

        assertThat(waitingRoom.validateToken(token, 3, "sara").valid()).isTrue();
        assertThat(waitingRoom.validateToken(token, 3, "ahmed").reason()).isEqualTo("TOKEN_FOR_ANOTHER_CLIENT");
        assertThat(waitingRoom.validateToken(token, 4, "sara").reason()).isEqualTo("TOKEN_FOR_ANOTHER_EVENT");
        assertThat(waitingRoom.validateToken("nope", 3, "sara").valid()).isFalse();

        // Un client admis qui rejoint à nouveau garde son jeton.
        assertThat(waitingRoom.join(3, "sara").entryToken()).isEqualTo(token);
    }

    @Test
    void leaveRemovesClientAndRevokesToken() {
        waitingRoom.join(5, "sara");
        waitingRoom.admitBatch(5);
        String token = waitingRoom.status(5, "sara").entryToken();

        waitingRoom.leave(5, "sara");

        assertThat(waitingRoom.status(5, "sara").state()).isEqualTo(QueueState.NOT_IN_QUEUE);
        assertThat(waitingRoom.validateToken(token, 5, "sara").valid()).isFalse();
    }

    @Test
    void concurrentJoinsGiveDistinctPositions() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<Long>> joins = IntStream.range(0, 200)
                    .mapToObj(i -> (Callable<Long>) () -> waitingRoom.join(9, "user-" + i).position())
                    .toList();
            Set<Long> positions = new HashSet<>();
            for (var f : pool.invokeAll(joins)) {
                positions.add(f.get());
            }
            assertThat(positions).hasSize(200);
            assertThat(waitingRoom.stats(9).waiting()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }
}
