package com.tradegene.api_gateway.commandservice.infrastructure.adapter.messaging.in;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.infrastructure.config.RedisConfig;
import com.tradegene.api_gateway.support.LoopbackOnlyRedisConfiguration;
import com.tradegene.api_gateway.support.RedisTestContainer;

import io.lettuce.core.RedisConnectionException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.publisher.Mono;

/** 라우트 신호 구독 (실제 Redis): Redis 없이 기동, 적재 실패, 종료, 구독하지 않는 원천. */
@ExtendWith(OutputCaptureExtension.class)
class RouteConsumerTest {

    private static final Duration LIMIT = Duration.ofSeconds(20);

    private static final String CHANNEL = "api-gateway-route.reload.main";

    @Import({RouteConsumer.class, RedisConfig.class})
    @ImportAutoConfiguration({RedisAutoConfiguration.class, RedisReactiveAutoConfiguration.class, LoopbackOnlyRedisConfiguration.class})
    static class App {
    }

    private final AtomicInteger reloads = new AtomicInteger();

    private RouteUseCase routeUseCase(Mono<Void> result) {
        return new RouteUseCase() {
            @Override
            public Mono<Void> reload() {
                reloads.incrementAndGet();
                return result;
            }

            @Override
            public Mono<Void> reloadAll() {
                return Mono.error(new UnsupportedOperationException());
            }
        };
    }

    private ConfigurableApplicationContext start(Mono<Void> result) {
        return new SpringApplicationBuilder(App.class).web(WebApplicationType.NONE)
                .initializers(context -> context.getBeanFactory().registerSingleton("routeUseCase", routeUseCase(result)))
                .initializers(context -> context.getBeanFactory().registerSingleton("meterRegistry", new SimpleMeterRegistry()))
                .run("--gateway.route.source=database", "--spring.main.banner-mode=off",
                        "--spring.data.redis.port=" + RedisTestContainer.port());
    }

    private void awaitReloads(int expected) {
        await().atMost(LIMIT).pollInterval(Duration.ofMillis(20)).until(() -> reloads.get() >= expected);
        assertThat(reloads).hasValue(expected);
    }

    private static int subscribers() {
        return Integer.parseInt(RedisTestContainer.execute("PUBSUB", "NUMSUB", CHANNEL).split("\\R")[1].trim());
    }

    private static List<String> lines(String output, String text) {
        return output.lines().filter(line -> line.contains(text)).toList();
    }

    @Test
    @EnabledIf("com.tradegene.api_gateway.support.RedisTestContainer#isDockerAvailable")
    @DisplayName("Redis 없이 기동하면 5초마다 다시 구독하고 실패 로그는 한 번만 남김. Redis가 켜지면 회복 로그와 함께 한 번 적재하고 신호를 받음")
    void Redis_없이_기동(CapturedOutput output) throws InterruptedException {
        RedisTestContainer.start();
        RedisTestContainer.shutDown();
        try (ConfigurableApplicationContext context = start(Mono.empty())) {
            try {
                await().atMost(LIMIT).until(() -> !lines(output.getAll(), "라우트 신호 구독 실패").isEmpty());
                // 두 번째 시도까지 실패하게 둠
                Thread.sleep(6000);
                assertThat(lines(output.getAll(), "라우트 신호 구독 실패")).singleElement().asString().contains("[WARN]").containsPattern("오류=\\w+$");
                assertThat(context.getBean(MeterRegistry.class).get("api-gateway.redis-failure").tag("operation", "subscribe").counter().count())
                        .isGreaterThanOrEqualTo(2);
                assertThat(reloads).hasValue(0);
            } finally {
                RedisTestContainer.restore();
            }

            awaitReloads(1);
            assertThat(lines(output.getAll(), "라우트 신호 구독 회복")).hasSize(1);
            RedisTestContainer.execute("PUBLISH", CHANNEL, "{}");
            awaitReloads(2);
        }
        assertThat(lines(output.getAll(), ":" + RedisTestContainer.port())).as("Redis 주소가 나온 로그").isEmpty();
    }

    @Test
    @EnabledIf("com.tradegene.api_gateway.support.RedisTestContainer#isDockerAvailable")
    @DisplayName("적재가 실패해도 구독은 이어지고, 종료하면 구독이 거둬지며 실패 로그가 남지 않음")
    void 적재_실패와_종료(CapturedOutput output) {
        RedisTestContainer.start();
        ConfigurableApplicationContext context = start(Mono.error(new IllegalStateException("test")));
        try {
            awaitReloads(1);
            RedisTestContainer.execute("PUBLISH", CHANNEL, "{}");
            awaitReloads(2);
            RedisTestContainer.execute("PUBLISH", CHANNEL, "{}");
            awaitReloads(3);
            assertThat(subscribers()).isEqualTo(1);
        } finally {
            context.close();
        }

        await().atMost(LIMIT).until(() -> subscribers() == 0);
        assertThat(lines(output.getAll(), "라우트 신호 구독 실패")).isEmpty();
        assertThat(lines(output.getAll(), "[ERROR]")).isEmpty();
    }

    @Test
    @EnabledIf("com.tradegene.api_gateway.support.RedisTestContainer#isDockerAvailable")
    @DisplayName("Redis가 끊긴 채 종료해도 구독을 다시 시도하지 않음")
    void 끊긴_채_종료(CapturedOutput output) throws InterruptedException {
        RedisTestContainer.start();
        ConfigurableApplicationContext context = start(Mono.empty());
        awaitReloads(1);
        RedisTestContainer.shutDown();
        int before;
        try {
            before = output.getAll().length();
            context.close();
            Thread.sleep(6000);
        } finally {
            RedisTestContainer.restore();
        }

        assertThat(lines(output.getAll().substring(before), "라우트 신호 구독")).isEmpty();
        assertThat(lines(output.getAll().substring(before), "[ERROR]")).isEmpty();
        assertThat(lines(output.getAll(), ":" + RedisTestContainer.port())).as("Redis 주소가 나온 로그").isEmpty();
        assertThat(subscribers()).isZero();
        assertThat(reloads).hasValue(1);
    }

    @Test
    @DisplayName("Redis에 접속하는 도중에 종료해도 Redis 주소가 로그에 나오지 않음")
    void 접속_중_종료(CapturedOutput output) throws InterruptedException {
        ReactiveRedisConnectionFactory connectionFactory = mock(ReactiveRedisConnectionFactory.class);
        AtomicBoolean interrupted = new AtomicBoolean();
        when(connectionFactory.getReactiveConnection()).thenAnswer(invocation -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                interrupted.set(true);
            }
            throw new RedisConnectionException("Unable to connect to 192.0.2.1:6379");
        });
        RouteConsumer routeConsumer = new RouteConsumer(routeUseCase(Mono.empty()), connectionFactory, new SimpleMeterRegistry());
        ReflectionTestUtils.setField(routeConsumer, "routeSource", Code.ROUTE_SOURCE_DATABASE);

        routeConsumer.subRouteReload();
        Thread.sleep(300);
        routeConsumer.destroy();
        Thread.sleep(500);

        assertThat(interrupted).isTrue();
        assertThat(output.getAll()).doesNotContain("192.0.2.1");
    }

    @ParameterizedTest
    @DisplayName("원천이 properties나 compare면 Redis에 접속하지 않음")
    @ValueSource(strings = {Code.ROUTE_SOURCE_PROPERTIES, Code.ROUTE_SOURCE_COMPARE})
    void 구독하지_않는_원천(String routeSource) throws InterruptedException {
        ReactiveRedisConnectionFactory connectionFactory = mock(ReactiveRedisConnectionFactory.class);
        RouteConsumer routeConsumer = new RouteConsumer(routeUseCase(Mono.empty()), connectionFactory, new SimpleMeterRegistry());
        ReflectionTestUtils.setField(routeConsumer, "routeSource", routeSource);

        routeConsumer.subRouteReload();
        Thread.sleep(300);

        verifyNoInteractions(connectionFactory);
        assertThat(reloads).hasValue(0);
    }
}
