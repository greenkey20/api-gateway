package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;
import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.CachingRouteLocator;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;

import reactor.core.publisher.Flux;

/** 게이트웨이에 넘기는 라우트의 값, 게이트웨이가 새 목록으로 바꾸지 못했을 때의 복구. */
class RouteCacheStoreImplTest {

    private static List<RouteLoadDomainServiceOutput.Row> rows(String serviceName) {
        RouteLoadDomainServiceOutput.Row row = new RouteLoadDomainServiceOutput.Row();
        row.setRouteId(serviceName);
        row.setPredicates(List.of("Path=/app/" + serviceName + "/**", "Method=GET"));
        row.setFilters(List.of("StripPrefix=2"));
        row.setUri(URI.create("http://" + serviceName + ":8000"));
        row.setOrder(3);
        return List.of(row);
    }

    @Test
    @DisplayName("갱신이 실패하거나 결과가 없거나 예외가 나면 이전 목록으로 되돌리고, 첫 적재 전이면 적재하지 않은 상태 그대로임")
    void 갱신_실패는_이전_목록() {
        CachingRouteLocator source = new CachingRouteLocator(Flux::empty);
        AtomicReference<RouteCacheStoreImpl> store = new AtomicReference<>();
        AtomicReference<Runnable> refresh = new AtomicReference<>();
        store.set(new RouteCacheStoreImpl(event -> refresh.get().run()));
        RouteCacheStoreImpl routeCacheStore = store.get();
        ReflectionTestUtils.setField(routeCacheStore, "routeSource", Code.ROUTE_SOURCE_DATABASE);
        Runnable succeed = () -> routeCacheStore.onApplicationEvent(new RefreshRoutesResultEvent(source));
        List<Runnable> failures = List.of(
                () -> routeCacheStore.onApplicationEvent(new RefreshRoutesResultEvent(source, new IllegalStateException("test"))),
                () -> { },
                () -> {
                    throw new IllegalArgumentException("test");
                });

        for (Runnable failure : failures) {
            refresh.set(failure);
            assertThatThrownBy(() -> routeCacheStore.replace(rows("rule"))).isInstanceOf(RuntimeException.class);
            assertThat(routeCacheStore.isLoaded()).isFalse();
            assertThat(ids(routeCacheStore)).isEmpty();
        }

        refresh.set(succeed);
        routeCacheStore.replace(rows("common"));
        RouteDefinition expected = new RouteDefinition();
        expected.setId("common");
        expected.setPredicates(List.of(new PredicateDefinition("Path=/app/common/**"), new PredicateDefinition("Method=GET")));
        expected.setFilters(List.of(new FilterDefinition("StripPrefix=2")));
        expected.setUri(URI.create("http://common:8000"));
        expected.setOrder(3);
        assertThat(routeCacheStore.getRouteDefinitions().collectList().block()).containsExactly(expected);
        for (Runnable failure : failures) {
            refresh.set(failure);
            assertThatThrownBy(() -> routeCacheStore.replace(rows("rule"))).isInstanceOf(RuntimeException.class);
            assertThat(routeCacheStore.isLoaded()).isTrue();
            assertThat(ids(routeCacheStore)).containsExactly("common");
        }
    }

    private static List<String> ids(RouteCacheStoreImpl routeCacheStore) {
        return routeCacheStore.getRouteDefinitions().map(RouteDefinition::getId).collectList().block();
    }
}
