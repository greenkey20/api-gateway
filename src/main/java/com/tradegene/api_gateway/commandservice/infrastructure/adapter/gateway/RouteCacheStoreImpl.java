package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.GatewayProperties;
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

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * DB에서 만든 라우트를 게이트웨이 메모리에 두고 Spring Cloud Gateway에 넘김. 기존 서비스의 CacheStore와 달리 Redis가 아님.
 * - 게이트웨이는 기동 스레드에서 이 목록을 기다리므로(WeightCalculatorWebFilter) 여기서 DB를 읽지 않음 → DB가 멈춰 있어도 기동함
 * - Route가 아니라 RouteDefinition을 넘겨야 default-filters(CORS 헤더 중복 제거)가 붙음
 * - 필터는 앞 두 칸(/app/<서비스>)을 떼는 StripPrefix뿐임 → 라우트 필터가 인증 뒤에 신원 헤더를 다시 넣을 수 없음
 */
@Component
@RequiredArgsConstructor
public class RouteCacheStoreImpl implements RouteCacheStore, RouteDefinitionLocator, ApplicationListener<RefreshRoutesResultEvent> {

    private static final String SERVICE_PORT = ":8000";

    private final ApplicationEventPublisher eventPublisher;

    private final GatewayProperties gatewayProperties;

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

    // 게이트웨이(CachingRouteLocator)는 새 라우트를 모두 만든 뒤 한 번에 바꾸고, 실패하면 이전 라우트를 그대로 둠.
    // 이벤트는 이 스레드에서 처리되므로 publishEvent가 끝나면 결과가 나와 있음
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
    public void compare(List<RouteLoadDomainServiceOutput.Row> routes) {
        Map<String, RouteDefinition> database = _byId(_toDefinitions(routes));
        Map<String, RouteDefinition> properties = _byId(gatewayProperties.getRoutes());

        List<String> differences = new ArrayList<>();
        TreeSet<String> ids = new TreeSet<>(database.keySet());
        ids.addAll(properties.keySet());
        for (String id : ids) {
            if (!properties.containsKey(id)) {
                differences.add(id + "(DB에만 있음)");
            } else if (!database.containsKey(id)) {
                differences.add(id + "(설정 파일에만 있음)");
            } else {
                String fields = _differentFields(database.get(id), properties.get(id));
                if (!fields.isEmpty()) {
                    differences.add(id + "(" + fields + " 다름)");
                }
            }
        }
        if (!differences.isEmpty()) {
            throw new DomainException(ErrorInfo.ERROR_1008,
                    "설정 파일의 라우트와 다름 " + differences.size() + "건: " + String.join(", ", differences));
        }
    }

    @Override
    public boolean isLoaded() {
        return !Code.ROUTE_SOURCE_DATABASE.equals(routeSource) || loaded.get();
    }

    private List<RouteDefinition> _toDefinitions(List<RouteLoadDomainServiceOutput.Row> routes) {
        return routes.stream().map(this::_toDefinition).toList();
    }

    // 설정 파일의 라우트와 같은 모양
    private RouteDefinition _toDefinition(RouteLoadDomainServiceOutput.Row route) {
        List<PredicateDefinition> predicates = new ArrayList<>();
        predicates.add(new PredicateDefinition("Path=" + route.getRequestPath()));
        if (!Code.HTTP_METHOD_ALL.equals(route.getHttpMethod())) {
            predicates.add(new PredicateDefinition("Method=" + route.getHttpMethod()));
        }

        RouteDefinition definition = new RouteDefinition();
        definition.setId(route.getRouteId());
        definition.setUri(URI.create("http://" + route.getServiceName() + SERVICE_PORT));
        definition.setPredicates(predicates);
        definition.setFilters(List.of(new FilterDefinition("StripPrefix=2")));
        definition.setOrder(route.getOrder());
        return definition;
    }

    private Map<String, RouteDefinition> _byId(List<RouteDefinition> routes) {
        return routes.stream().collect(Collectors.toMap(RouteDefinition::getId, Function.identity(),
                (first, second) -> {
                    throw new IllegalStateException("라우트 id가 겹침: " + first.getId());
                }, TreeMap::new));
    }

    // 순서값은 보지 않음: 설정 파일에는 순서값이 없고, 서비스 단위 라우트는 경로가 서로 겹치지 않음
    private String _differentFields(RouteDefinition database, RouteDefinition properties) {
        List<String> fields = new ArrayList<>();
        if (!Objects.equals(database.getPredicates(), properties.getPredicates())) {
            fields.add("predicates");
        }
        if (!Objects.equals(database.getFilters(), properties.getFilters())) {
            fields.add("filters");
        }
        if (!Objects.equals(database.getUri(), properties.getUri())) {
            fields.add("uri");
        }
        return String.join(" ", fields);
    }
}
