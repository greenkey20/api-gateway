package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;
import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * DB에서 만든 라우트를 게이트웨이 메모리에 두고 Spring Cloud Gateway에 넘김. 기존 서비스의 CacheStore와 달리 Redis가 아님.
 * - 게이트웨이는 기동 스레드에서 이 목록을 기다리므로(WeightCalculatorWebFilter) 여기서 DB를 읽지 않음 → DB가 멈춰 있어도 기동함
 * - Route가 아니라 RouteDefinition을 넘겨야 default-filters(CORS 헤더 중복 제거)가 붙음
 */
@Component
@RequiredArgsConstructor
public class RouteCacheStoreImpl implements RouteCacheStore, RouteDefinitionLocator, ApplicationListener<RefreshRoutesResultEvent> {

    private final ApplicationEventPublisher eventPublisher;

    private final AtomicReference<List<RouteDefinition>> definitions = new AtomicReference<>(List.of());

    private final AtomicReference<RefreshRoutesResultEvent> refreshResult = new AtomicReference<>();

    private final AtomicBoolean loaded = new AtomicBoolean();

    @Value("${gateway.route.source}")
    private String routeSource;

    @Override
    public Flux<RouteDefinition> getRouteDefinitions() {
        return Flux.defer(() -> Flux.fromIterable(definitions.get()));
    }

    @Override
    public void onApplicationEvent(RefreshRoutesResultEvent event) {
        refreshResult.set(event);
    }

    /**
     * 게이트웨이(CachingRouteLocator)는 새 라우트를 모두 만든 뒤 한 번에 바꾸고, 실패하면 이전 라우트를 그대로 둠.
     * 이벤트는 이 스레드에서 처리되므로 publishEvent가 끝나면 결과가 나와 있음
     */
    @Override
    public synchronized void replace(List<RouteLoadDomainServiceOutput.Row> routes) {
        List<RouteDefinition> previous = definitions.getAndSet(_toDefinitions(routes));
        refreshResult.set(null);
        boolean replaced = false;
        try {
            eventPublisher.publishEvent(new RefreshRoutesEvent(this));
            RefreshRoutesResultEvent result = refreshResult.get();
            if (result == null || !result.isSuccess()) {
                throw new IllegalStateException("게이트웨이가 새 라우트로 바꾸지 못함", result == null ? null : result.getThrowable());
            }
            replaced = true;
        } finally {
            if (!replaced) {
                definitions.set(previous);
            }
        }
        loaded.set(true);
    }

    @Override
    public boolean isLoaded() {
        return !Code.ROUTE_SOURCE_DATABASE.equals(routeSource) || loaded.get();
    }

    private List<RouteDefinition> _toDefinitions(List<RouteLoadDomainServiceOutput.Row> routes) {
        return routes.stream().map(this::_toDefinition).toList();
    }

    private RouteDefinition _toDefinition(RouteLoadDomainServiceOutput.Row route) {
        RouteDefinition definition = new RouteDefinition();
        definition.setId(route.getRouteId());
        definition.setUri(route.getUri());
        definition.setPredicates(route.getPredicates().stream().map(PredicateDefinition::new).toList());
        definition.setFilters(route.getFilters().stream().map(FilterDefinition::new).toList());
        definition.setOrder(route.getOrder());
        return definition;
    }
}
