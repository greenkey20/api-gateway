package com.tradegene.api_gateway.commandservice.infrastructure.adapter.messaging.out;

import com.google.gson.Gson;
import com.tradegene.api_gateway.commandservice.application.dto.RouteReloadProducerDto;
import com.tradegene.api_gateway.commandservice.application.ports.out.RouteProducer;
import com.tradegene.api_gateway.web.RequestAttributes;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.function.Consumer;

/**
 * 라우트 신호를 Redis 채널로 보냄. 결과는 라우트 적재와 같은 logger(route-load)로 남김 → LOG_LEVEL이 ERROR여도 보임.
 * 보내지 못하면 다시 보내지 않음: 다른 인스턴스는 주기적 재적재로 맞춰짐 (ADR-013).
 */
@Slf4j(topic = "route-load")
@Service
@RequiredArgsConstructor
public class RouteProducerImpl implements RouteProducer {

    private static final String SIGNAL_METRIC = "api-gateway.route-signal";

    // 받을 곳이 없어진 오류를 처리할 함수를 이 구독에만 지정하는 Reactor의 키
    private static final String DROPPED_ERROR_KEY = "reactor.onErrorDropped.local";

    private final ReactiveStringRedisTemplate redisTemplate;
    private final MeterRegistry meterRegistry;

    @Value("${gateway.route.signal-timeout}")
    private Duration timeout;

    @Override
    public Mono<Void> pubRouteReload(RouteReloadProducerDto input) {
        String topic = "api-gateway-route.reload.main";
        String jsonString = new Gson().toJson(input);
        return Mono.deferContextual(context -> _publish(topic, jsonString, context.getOrDefault(RequestAttributes.TRACE_ID, null)));
    }

    private Mono<Void> _publish(String topic, String jsonString, String traceId) {
        // 첫 명령은 Redis에 접속할 때까지 스레드를 붙잡으므로 이벤트 루프 밖에서 시작함
        return Mono.defer(() -> redisTemplate.convertAndSend(topic, jsonString))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(timeout)
                .doOnSuccess(count -> _count("success"))
                // 라이브러리(Lettuce)의 예외가 그대로 오는 경우도 있어 종류를 가리지 않음
                .onErrorResume(ex -> {
                    _recordFailure(ex, traceId);
                    return Mono.empty();
                })
                // 제한 시간 뒤 늦게 난 오류는 Reactor가 예외 문구째 로그에 남기는데, 그 문구에 Redis 주소가 있어 버림.
                // 제한 시간에 걸린 실패는 위에서 이미 남김. 부른 쪽이 요청을 취소했으면 남지 않고 다음 주기가 맞춤
                .contextWrite(context -> context.put(DROPPED_ERROR_KEY, (Consumer<Throwable>) ex -> { }))
                .then();
    }

    /** 예외 문구에는 Redis 주소가 들어 있어 종류의 이름만 남김 */
    private void _recordFailure(Throwable ex, String traceId) {
        _count("failure");
        try (MDC.MDCCloseable ignored = MDC.putCloseable(RequestAttributes.TRACE_ID_MDC_KEY, traceId)) {
            log.warn("라우트 신호 발행 실패, 다른 인스턴스는 다음 주기에 반영됨 오류={}", NestedExceptionUtils.getMostSpecificCause(ex).getClass().getSimpleName());
        }
    }

    private void _count(String result) {
        Counter.builder(SIGNAL_METRIC)
                .description("라우트 신호를 보낸 횟수")
                .tag("result", result)
                .register(meterRegistry)
                .increment();
    }
}
