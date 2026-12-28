package com.tradegene.api_gateway.commandservice.infrastructure.adapter.messaging.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.application.dto.RouteReloadProducerDto;

import io.lettuce.core.RedisConnectionException;
import io.lettuce.core.RedisException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** 신호 발행: 보내는 값, 전체 제한 시간, 실패를 오류로 넘기지 않는 것 (실제 Redis 장애는 RouteSyncTest). */
@ExtendWith(OutputCaptureExtension.class)
class RouteProducerImplTest {

    private static final Duration LIMIT = Duration.ofSeconds(5);

    private final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    private void publish(Mono<Long> answer) {
        when(redisTemplate.convertAndSend("api-gateway-route.reload.main", "{}")).thenReturn(answer);
        RouteProducerImpl routeProducer = new RouteProducerImpl(redisTemplate, meterRegistry);
        ReflectionTestUtils.setField(routeProducer, "timeout", Duration.ofMillis(200));
        // 관리 API처럼 이벤트 루프에서 부름
        routeProducer.pubRouteReload(new RouteReloadProducerDto()).subscribeOn(Schedulers.parallel()).block(LIMIT);
    }

    private double count(String result) {
        return meterRegistry.get("api-gateway.route-signal").tag("result", result).counter().count();
    }

    @Test
    @DisplayName("정해진 채널에 빈 JSON을 막혀도 되는 스레드에서 보내고 성공으로 셈")
    void 발행() {
        AtomicBoolean nonBlockingThread = new AtomicBoolean(true);

        publish(Mono.fromSupplier(() -> {
            nonBlockingThread.set(Schedulers.isInNonBlockingThread());
            return 0L;
        }));

        assertThat(nonBlockingThread).isFalse();
        assertThat(count("success")).isEqualTo(1);
    }

    @Test
    @DisplayName("Redis가 끝내 답하지 않으면 전체 제한 시간 뒤 실패로 세고 정상으로 끝남")
    void 제한_시간() {
        publish(Mono.never());

        assertThat(count("failure")).isEqualTo(1);
    }

    @Test
    @DisplayName("라이브러리 예외가 그대로 와도 실패로 세고 정상으로 끝남")
    void 라이브러리_예외() {
        publish(Mono.error(new RedisException("Currently not connected. Commands are rejected.")));

        assertThat(count("failure")).isEqualTo(1);
    }

    @Test
    @DisplayName("제한 시간 뒤 늦게 접속에 실패해도 Redis 주소가 로그에 나오지 않고 실패는 한 번만 셈")
    void 늦은_접속_실패(CapturedOutput output) throws InterruptedException {
        AtomicBoolean interrupted = new AtomicBoolean();

        publish(Mono.fromCallable(() -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                interrupted.set(true);
            }
            throw new RedisConnectionException("Unable to connect to 192.0.2.1:6379");
        }));
        Thread.sleep(500);

        assertThat(interrupted).isTrue();
        assertThat(output.getAll()).contains("라우트 신호 발행 실패").doesNotContain("192.0.2.1");
        assertThat(count("failure")).isEqualTo(1);
    }
}
