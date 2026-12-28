package com.tradegene.api_gateway.commandservice.infrastructure.adapter.messaging.in;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.ReactiveSubscription;
import org.springframework.data.redis.connection.SubscriptionListener;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.ReactiveRedisMessageListenerContainer;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 라우트 신호를 받아 다시 적재함. gateway.route.source가 database일 때만 Redis에 접속함.
 * - 기동을 붙잡지 않음: Redis가 없어도 게이트웨이는 뜨고, 구독될 때까지 다시 함
 * - 구독된 뒤에 끊기면 라이브러리가 다시 접속해 구독함. 끊긴 동안의 신호는 오지 않으므로 구독이 확인될 때마다 한 번 적재함
 */
@Slf4j(topic = "route-load")
@RequiredArgsConstructor
@Component
public class RouteConsumer implements DisposableBean {

    private static final Duration RETRY_INTERVAL = Duration.ofSeconds(5);

    private final RouteUseCase routeUseCase;
    private final ReactiveRedisConnectionFactory connectionFactory;
    private final MeterRegistry meterRegistry;

    private final Disposable.Swap subscription = Disposables.swap();

    // 구독에 실패한 상태인지. 되풀이되는 실패를 로그로 한 번만 남기려고 둠
    private final AtomicBoolean failed = new AtomicBoolean();

    @Value("${gateway.route.source}")
    private String routeSource;

    @EventListener(ApplicationReadyEvent.class)
    public void subRouteReload() {
        if (!Code.ROUTE_SOURCE_DATABASE.equals(routeSource)) {
            return;
        }
        // 컨테이너는 만들 때 접속하며 스레드를 붙잡고, 접속에 한 번 실패하면 계속 실패함 → 시도할 때마다 이벤트 루프 밖에서 새로 만들고 닫음
        subscription.update(Flux.usingWhen(
                        Mono.fromSupplier(() -> new ReactiveRedisMessageListenerContainer(connectionFactory)),
                        this::_receive,
                        ReactiveRedisMessageListenerContainer::destroyLater)
                .subscribeOn(Schedulers.boundedElastic())
                .doOnError(this::_logFailure)
                .retryWhen(Retry.fixedDelay(Long.MAX_VALUE, RETRY_INTERVAL))
                .subscribe(message -> _reload()));
    }

    /** 종료하면 구독을 거두고 다시 시도하지 않음 */
    @Override
    public void destroy() {
        subscription.dispose();
    }

    private Flux<ReactiveSubscription.Message<String, String>> _receive(ReactiveRedisMessageListenerContainer container) {
        String topic = "api-gateway-route.reload.main";
        return container.receive(List.of(ChannelTopic.of(topic)), new SubscriptionListener() {
            @Override
            public void onChannelSubscribed(byte[] subscribed, long count) {
                _logRecovery();
                _reload();
            }
        });
    }

    /** Redis의 이벤트 루프에서 불리므로 끝나기를 기다리지 않음. 실패는 RouteUseCase가 로그로 남기고 구독은 이어짐 */
    private void _reload() {
        routeUseCase.reload().onErrorComplete().subscribe();
    }

    /** 예외 문구에는 Redis 주소가 들어 있어 종류의 이름만 남김 */
    private void _logFailure(Throwable ex) {
        Counter.builder("api-gateway.redis-failure")
                .description("Redis 연결과 구독에 실패한 횟수")
                .tag("operation", "subscribe")
                .register(meterRegistry)
                .increment();
        if (failed.compareAndSet(false, true)) {
            log.warn("라우트 신호 구독 실패, 구독될 때까지 {}초마다 다시 함 오류={}", RETRY_INTERVAL.toSeconds(),
                    NestedExceptionUtils.getMostSpecificCause(ex).getClass().getSimpleName());
        }
    }

    private void _logRecovery() {
        if (failed.compareAndSet(true, false)) {
            log.info("라우트 신호 구독 회복");
        }
    }
}
