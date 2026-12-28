package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;

import com.tradegene.api_gateway.support.LoopbackOnlyRedisConfiguration;

/**
 * 테스트 전용 Redis 외부 연결 차단기 자기 검증: 127.0.0.1이 아닌 Redis 주소면 컨텍스트가 뜨지 않는지 확인함.
 * 192.0.2.1은 문서용 예약 주소(RFC 5737 TEST-NET-1)라 실제 서버가 없음. Redis에 접속하지 않으므로 Docker가 없어도 돎.
 */
class RedisGuardTest {

    private static final String OUTSIDE = "테스트 중 127.0.0.1 밖 Redis 주소 차단";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RedisAutoConfiguration.class, LoopbackOnlyRedisConfiguration.class));

    @Test
    @DisplayName("127.0.0.1이면 컨텍스트가 뜸")
    void 허용() {
        contextRunner.withPropertyValues("spring.data.redis.host=127.0.0.1")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(ReactiveRedisConnectionFactory.class));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("127.0.0.1이 아닌 주소, 이름, URL, 여러 서버 설정은 모두 기동 실패")
    @ValueSource(strings = {
            "spring.data.redis.host=192.0.2.1",
            "spring.data.redis.host=redis",
            "spring.data.redis.host=localhost",
            "spring.data.redis.url=redis://192.0.2.1:6379",
            "spring.data.redis.cluster.nodes=127.0.0.1:6379",
            "spring.data.redis.sentinel.master=main spring.data.redis.sentinel.nodes=127.0.0.1:26379"})
    void 차단(String properties) {
        contextRunner.withPropertyValues(properties.split(" "))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining(OUTSIDE)
                            .hasMessageNotContaining("192.0.2.1");
                });
    }

    @Test
    @DisplayName("주소를 읽을 수 없는 Redis 연결 빈도 기동 실패")
    void 모르는_연결_차단() {
        contextRunner.withBean("unknown", ReactiveRedisConnectionFactory.class, () -> mock(ReactiveRedisConnectionFactory.class))
                .withPropertyValues("spring.data.redis.host=127.0.0.1")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("테스트 Redis 주소를 읽지 못해 차단: bean=unknown");
                });
    }
}
