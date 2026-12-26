package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;
import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.CachingRouteLocator;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.exception.DomainException;

import reactor.core.publisher.Flux;

/** 설정 파일의 라우트와 비교하는 기준, 게이트웨이가 새 목록으로 바꾸지 못했을 때의 복구. */
class RouteCacheStoreImplTest {

    private static List<RouteLoadDomainServiceOutput.Row> rows(String serviceName) {
        RouteLoadDomainServiceOutput.Row row = new RouteLoadDomainServiceOutput.Row();
        row.setRouteId(serviceName);
        row.setHttpMethod("ALL");
        row.setRequestPath("/app/" + serviceName + "/**");
        row.setServiceName(serviceName);
        row.setOrder(0);
        return List.of(row);
    }

    static Stream<Arguments> differentValues() {
        return Stream.of(
                Arguments.of("uri", (Consumer<RouteDefinition>) route -> route.setUri(URI.create("http://rule:8001"))),
                Arguments.of("filters", (Consumer<RouteDefinition>) route -> route.setFilters(List.of(new FilterDefinition("StripPrefix=1")))),
                Arguments.of("predicates", (Consumer<RouteDefinition>) route -> route.setPredicates(
                        List.of(new PredicateDefinition("Path=/app/rule/**"), new PredicateDefinition("Method=GET")))));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("id가 같아도 값이 다르면 id와 항목 이름을 알려 줌")
    @MethodSource("differentValues")
    void 값이_다름(String field, Consumer<RouteDefinition> change) {
        RouteDefinition fromFile = new RouteDefinition();
        fromFile.setId("rule");
        fromFile.setUri(URI.create("http://rule:8000"));
        fromFile.setPredicates(List.of(new PredicateDefinition("Path=/app/rule/**")));
        fromFile.setFilters(List.of(new FilterDefinition("StripPrefix=2")));
        GatewayProperties properties = new GatewayProperties();
        properties.setRoutes(List.of(fromFile));
        RouteCacheStoreImpl routeCacheStore = new RouteCacheStoreImpl(event -> { }, properties);
        routeCacheStore.compare(rows("rule"));

        change.accept(fromFile);

        assertThatThrownBy(() -> routeCacheStore.compare(rows("rule"))).isInstanceOf(DomainException.class)
                .hasMessageContaining("다름 1건: rule(" + field + " 다름)");
    }

    @Test
    @DisplayName("갱신이 실패하거나 결과가 없거나 예외가 나면 이전 목록으로 되돌리고, 첫 적재 전이면 적재하지 않은 상태 그대로임")
    void 갱신_실패는_이전_목록() {
        CachingRouteLocator source = new CachingRouteLocator(Flux::empty);
        AtomicReference<RouteCacheStoreImpl> store = new AtomicReference<>();
        AtomicReference<Runnable> refresh = new AtomicReference<>();
        store.set(new RouteCacheStoreImpl(event -> refresh.get().run(), new GatewayProperties()));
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
