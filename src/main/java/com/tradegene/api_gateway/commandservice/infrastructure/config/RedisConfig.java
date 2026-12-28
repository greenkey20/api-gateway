package com.tradegene.api_gateway.commandservice.infrastructure.config;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.event.connection.ConnectionActivatedEvent;
import io.lettuce.core.event.connection.ReconnectFailedEvent;
import io.lettuce.core.resource.ClientResources;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.data.redis.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import reactor.core.Disposable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Redis 클라이언트(Lettuce) 설정. 접속 주소와 제한 시간은 Spring Boot의 spring.data.redis.* 설정을 그대로 씀.
 */
@Slf4j(topic = "route-load")
@Configuration
public class RedisConfig {

    /**
     * 연결이 끊긴 동안 온 명령을 바로 실패시킴. 기본값은 다시 연결될 때까지 메모리에 쌓아 두는데,
     * WebFlux는 기다리는 스레드가 없어 쌓이는 수에 끝이 없음. 끊긴 연결을 다시 맺는 것은 그대로 라이브러리가 함.
     */
    @Bean
    public LettuceClientOptionsBuilderCustomizer rejectCommandsCustomizer() {
        return builder -> builder.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }

    /**
     * 끊긴 연결을 다시 맺지 못하는 것을 지표와 로그로 남김. 라이브러리가 직접 남기는 로그에는 Redis 주소가 있어 끄고(logback-spring.xml),
     * 같은 때에 오는 이벤트에서 오류 종류의 이름만 꺼냄. 되풀이되는 실패는 한 번만 로그로 남김.
     */
    @Bean(destroyMethod = "dispose")
    public Disposable redisConnectionLog(ClientResources clientResources, MeterRegistry meterRegistry) {
        AtomicBoolean failed = new AtomicBoolean();
        return clientResources.eventBus().get().subscribe(event -> {
            if (event instanceof ReconnectFailedEvent) {
                Counter.builder("api-gateway.redis-failure")
                        .description("Redis 연결과 구독에 실패한 횟수")
                        .tag("operation", "connect")
                        .register(meterRegistry)
                        .increment();
                if (failed.compareAndSet(false, true)) {
                    Throwable cause = NestedExceptionUtils.getMostSpecificCause(((ReconnectFailedEvent) event).getCause());
                    log.warn("Redis 연결 실패, 연결될 때까지 다시 함 오류={}", cause.getClass().getSimpleName());
                }
            } else if (event instanceof ConnectionActivatedEvent && failed.compareAndSet(true, false)) {
                log.info("Redis 연결 회복");
            }
        });
    }
}
