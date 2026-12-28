package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.InMemoryRouteDefinitionRepository;
import org.springframework.cloud.gateway.route.RouteDefinitionRepository;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Redis에 연결할 수 없을 때: 게이트웨이는 뜨고 헬스는 그대로이며 Redis 명령만 오류임.
 * Redis 주소는 테스트 설정의 연결되지 않는 주소(127.0.0.1:1). 확인할 때마다 명령을 먼저 보내 Redis 오류가 난 상태에서 봄.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient(timeout = "20s")
class RedisUnavailableTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    @Autowired
    private ApplicationContext context;

    private Throwable publishError;

    @BeforeEach
    void Redis_오류_상태() {
        publishError = catchThrowable(() -> Mono.defer(() -> redisTemplate.convertAndSend("redis-unavailable-test", "{}"))
                .subscribeOn(Schedulers.boundedElastic()).block(LIMIT));
    }

    @Test
    @DisplayName("Redis가 없어도 컨텍스트는 뜨고, 명령만 연결 오류로 끝남")
    void 명령만_오류() {
        assertThat(publishError).isInstanceOf(RedisConnectionFailureException.class)
                .hasStackTraceContaining("Connection refused");
    }

    @ParameterizedTest(name = "{0} → 200 UP")
    @DisplayName("Redis가 없어도 준비 상태, 생존, 전체 헬스는 200과 UP")
    @ValueSource(strings = {"/metrics/health/readiness", "/metrics/health/liveness", "/metrics/health"})
    void 헬스_정상(String path) {
        webTestClient.get().uri(path)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    @DisplayName("Redis 라이브러리가 들어와도 Spring Cloud Gateway의 라우트 저장소는 Redis로 바뀌지 않음")
    void 라우트_저장소_그대로() {
        assertThat(context.getBeansOfType(RouteDefinitionRepository.class).values())
                .hasSize(1).allMatch(InMemoryRouteDefinitionRepository.class::isInstance);
    }
}
