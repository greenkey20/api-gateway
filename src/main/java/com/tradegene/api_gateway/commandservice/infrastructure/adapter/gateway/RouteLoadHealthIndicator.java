package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.ReactiveHealthIndicator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * 준비 상태(readiness)에 넣는 항목 routeLoad: 라우트를 한 번 적재할 때까지 DOWN (ADR-002 U4).
 * 적재한 뒤에는 DB가 멈춰도 UP임 → 이미 받은 목록으로 계속 전달함.
 */
@Component
@RequiredArgsConstructor
public class RouteLoadHealthIndicator implements ReactiveHealthIndicator {

    private final RouteCacheStore routeCacheStore;

    @Override
    public Mono<Health> health() {
        return Mono.fromSupplier(() -> (routeCacheStore.isLoaded() ? Health.up() : Health.down()).build());
    }
}
