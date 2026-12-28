package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;

import reactor.core.publisher.Mono;

/** 기동한 뒤의 첫 적재: 한 번만 시작하고, 실패하면 다시 하고, 종료하면 멈춤. */
class RouteLoadRunnerTest {

    private static final Duration LIMIT = Duration.ofSeconds(5);

    @Import(RouteLoadRunner.class)
    static class App {
    }

    private final AtomicInteger loads = new AtomicInteger();

    private ConfigurableApplicationContext start(Mono<Void> result) {
        RouteUseCase routeUseCase = new RouteUseCase() {
            @Override
            public Mono<Void> reload() {
                return Mono.defer(() -> {
                    loads.incrementAndGet();
                    return result;
                });
            }

            @Override
            public Mono<Void> reloadAll() {
                return Mono.error(new UnsupportedOperationException());
            }
        };
        return new SpringApplicationBuilder(App.class).web(WebApplicationType.NONE)
                .initializers(context -> context.getBeanFactory().registerSingleton("routeUseCase", routeUseCase))
                .run("--gateway.route.load-retry-interval=50ms", "--spring.main.banner-mode=off");
    }

    @Test
    @DisplayName("성공하면 다시 하지 않아 적재는 한 번뿐임")
    void 한_번만_적재() throws InterruptedException {
        try (ConfigurableApplicationContext context = start(Mono.empty())) {
            assertThat(loads).hasValue(1);
            Thread.sleep(300);
            assertThat(loads).hasValue(1);
        }
    }

    @Test
    @DisplayName("실패하면 정한 간격으로 다시 하고, 종료하면 더 하지 않음")
    void 실패하면_다시_하고_종료하면_멈춤() throws InterruptedException {
        try (ConfigurableApplicationContext context = start(Mono.error(new IllegalStateException("test")))) {
            await().atMost(LIMIT).untilAsserted(() -> assertThat(loads).hasValueGreaterThan(3));
        }
        int stopped = loads.get();
        Thread.sleep(300);

        assertThat(loads).hasValue(stopped);
    }

    @Test
    @DisplayName("끝나지 않은 적재는 기동을 붙잡지 않고, 종료하면 취소됨")
    void 진행_중인_적재는_종료하면_취소() {
        AtomicBoolean cancelled = new AtomicBoolean();
        try (ConfigurableApplicationContext context = start(Mono.<Void>never().doOnCancel(() -> cancelled.set(true)))) {
            assertThat(context.isRunning()).isTrue();
            assertThat(cancelled).isFalse();
        }

        assertThat(cancelled).isTrue();
    }
}
