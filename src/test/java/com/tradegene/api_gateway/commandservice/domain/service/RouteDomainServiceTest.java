package com.tradegene.api_gateway.commandservice.domain.service;

import static com.tradegene.api_gateway.support.FakeApiReader.row;
import static com.tradegene.api_gateway.support.FakeApiReader.serviceRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.FakeApiReader;
import com.tradegene.api_gateway.support.FakeRouteCacheStore;
import com.tradegene.api_gateway.support.FakeRouteReader;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/** API 목록 검증 규칙과 라우트 순서, 조회한 목록을 메모리 목록에 반영하는 방법. */
class RouteDomainServiceTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static RouteDomainService service(FakeApiReader apiReader, FakeRouteCacheStore routeCacheStore, Duration loadTimeout) {
        return service(apiReader, new FakeRouteReader(List.of()), routeCacheStore, Code.ROUTE_SOURCE_DATABASE, loadTimeout);
    }

    private static RouteDomainService service(FakeApiReader apiReader, FakeRouteReader routeReader, FakeRouteCacheStore routeCacheStore,
            String routeSource, Duration loadTimeout) {
        RouteDomainService routeDomainService = new RouteDomainService(apiReader, routeReader, routeCacheStore);
        ReflectionTestUtils.setField(routeDomainService, "routeSource", routeSource);
        ReflectionTestUtils.setField(routeDomainService, "loadTimeout", loadTimeout);
        return routeDomainService;
    }

    /** 적재하고 돌려받은 라우트. 저장소에 넘긴 라우트와 같은지도 봄. 실패하면 저장소를 부르지 않았어야 함. */
    private List<RouteLoadDomainServiceOutput.Row> build(List<Api> apis) {
        FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();
        List<RouteLoadDomainServiceOutput.Row> routes;
        try {
            routes = service(new FakeApiReader(apis), routeCacheStore, LIMIT).load().block(LIMIT).getGrid();
        } catch (DomainException e) {
            assertNotCalled(routeCacheStore);
            throw e;
        }
        assertThat(routeCacheStore.replaced()).isEqualTo(routes);
        return routes;
    }

    private static void assertNotCalled(FakeRouteCacheStore routeCacheStore) {
        assertThat(routeCacheStore.replaced()).isNull();
    }

    private void assertRejected(List<Api> apis, String... messages) {
        assertThatThrownBy(() -> build(apis))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1008))
                .hasMessageContainingAll(messages);
    }

    private static Api changed(Consumer<Api> change) {
        Api api = row(7, "GET", "/app/rule-query/api/rule/{id}", "rule-query");
        change.accept(api);
        return api;
    }

    @Test
    @DisplayName("서비스 단위의 라우트 이름은 서비스 이름, API 단위는 <서비스>.<api_identification>")
    void 라우트_이름과_값() {
        List<RouteLoadDomainServiceOutput.Row> routes = build(List.of(serviceRow(1, "bond-order"),
                row(2, "POST", "/app/rule/api/rule/register", "rule")));

        assertThat(routes).extracting(RouteLoadDomainServiceOutput.Row::getRouteId, RouteLoadDomainServiceOutput.Row::getHttpMethod,
                        RouteLoadDomainServiceOutput.Row::getRequestPath, RouteLoadDomainServiceOutput.Row::getServiceName)
                .containsExactlyInAnyOrder(
                        tuple("bond-order", "ALL", "/app/bond-order/**", "bond-order"),
                        tuple("rule.API0000002", "POST", "/app/rule/api/rule/register", "rule"));
        assertThat(routes).extracting(RouteLoadDomainServiceOutput.Row::getPredicates, RouteLoadDomainServiceOutput.Row::getFilters,
                        RouteLoadDomainServiceOutput.Row::getUri)
                .containsExactlyInAnyOrder(
                        tuple(List.of("Path=/app/bond-order/**"), List.of("StripPrefix=2"), URI.create("http://bond-order:8000")),
                        tuple(List.of("Path=/app/rule/api/rule/register", "Method=POST"), List.of("StripPrefix=2"),
                                URI.create("http://rule:8000")));
        assertThat(routes).extracting(RouteLoadDomainServiceOutput.Row::getOrder).containsExactly(0, 1);
    }

    @Test
    @DisplayName("구체적인 경로가 먼저이고, 구체적인 정도가 같으면 경로 글자와 메서드 순. 받은 순서를 바꿔도 결과가 같음")
    void 순서() {
        List<Api> apis = new ArrayList<>(List.of(
                row(1, "GET", "/app/rule/api/{id}", "rule"),
                row(2, "GET", "/app/rule/{group}/list", "rule"),
                row(3, "POST", "/app/rule/api/list", "rule"),
                row(4, "GET", "/app/rule/api/list", "rule"),
                serviceRow(5, "bond-order")));
        List<String> expected = build(apis).stream().map(RouteLoadDomainServiceOutput.Row::getRouteId).toList();

        assertThat(expected).startsWith("rule.API0000004", "rule.API0000003").endsWith("bond-order");
        for (int i = 0; i < apis.size(); i++) {
            Collections.rotate(apis, 1);
            assertThat(build(apis)).extracting(RouteLoadDomainServiceOutput.Row::getRouteId).containsExactlyElementsOf(expected);
        }
        Collections.reverse(apis);
        assertThat(build(apis)).extracting(RouteLoadDomainServiceOutput.Row::getRouteId).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("활성 행이 없으면 거절")
    void 빈_목록() {
        assertRejected(List.of(), "등록된 API가 없음");
    }

    static Stream<Arguments> wrongRows() {
        return Stream.of(
                Arguments.of("api_identification 없음", changed(a -> a.setApiIdentification(null)), "api_identification"),
                Arguments.of("api_identification 모양", changed(a -> a.setApiIdentification("API1")), "api_identification"),
                Arguments.of("service_name 없음", changed(a -> a.setServiceName(null)), "service_name"),
                Arguments.of("service_name이 다른 주소", changed(a -> {
                    a.setServiceName("evil.example/x");
                    a.setRequestPath("/app/evil.example/x/api");
                }), "service_name"),
                Arguments.of("service_name 대문자", changed(a -> {
                    a.setServiceName("Rule");
                    a.setRequestPath("/app/Rule/api");
                }), "service_name"),
                Arguments.of("request_path 없음", changed(a -> a.setRequestPath(null)), "request_path"),
                Arguments.of("경로와 서비스가 다름", changed(a -> a.setRequestPath("/app/rule/api")), "request_path"),
                Arguments.of("예약 경로", changed(a -> a.setRequestPath("/api/user/login")), "request_path"),
                Arguments.of("http_method 없음", changed(a -> a.setHttpMethod(null)), "http_method"),
                Arguments.of("http_method 소문자", changed(a -> a.setHttpMethod("get")), "http_method"),
                Arguments.of("http_method가 표준이 아님", changed(a -> a.setHttpMethod("FOO")), "http_method"),
                Arguments.of("ALL인데 경로가 하나", changed(a -> a.setHttpMethod("ALL")), "ALL"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("한 행이라도 틀리면 전체를 거절하고 행 번호와 이유를 알려 줌")
    @MethodSource("wrongRows")
    void 잘못된_행(String name, Api wrong, String reason) {
        assertRejected(List.of(serviceRow(1, "bond-order"), wrong), "1건", "id=7 ", reason);
    }

    @ParameterizedTest(name = "[{0}]")
    @DisplayName("API 단위 경로에 쓸 수 없는 모양: 와일드카드, 쉼표, 공백, 빈 칸, 상위 경로, 인코딩, 정규식 변수, 같은 변수 두 번")
    @ValueSource(strings = {"/**", "/api/**", "/api/*", "/api/{*rest}", "/api/a,/admin", "/api/a b", "/api//a", "/api/", "/",
            "/../admin", "/./a", "/api/%2e%2e/a", "/api/{id:[0-9]+}", "/api/a?b=1", "/api/#{x}", "/api/a\nb", "/api/{id}/x/{id}"})
    void 잘못된_경로(String path) {
        assertRejected(List.of(row(7, "GET", "/app/rule" + path, "rule")), "id=7 ", "request_path");
    }

    @ParameterizedTest(name = "[{0}]")
    @DisplayName("게이트웨이 자신에게 가는 이름과 숫자로 시작하는 이름은 거절")
    @ValueSource(strings = {"localhost", "api-gateway", "127", "1rule"})
    void 잘못된_서비스_이름(String serviceName) {
        assertRejected(List.of(serviceRow(7, serviceName)), "id=7 ", "service_name");
    }

    @Test
    @DisplayName("겹치는 행: 같은 api_identification, 변수 이름만 다른 같은 경로, 한 서비스에 두 방식")
    void 겹치는_행() {
        Api sameIdentification = serviceRow(2, "rule");
        sameIdentification.setApiIdentification("API0000001");
        assertRejected(List.of(serviceRow(1, "bond-order"), sameIdentification), "id=2 ", "api_identification", "id=1과 겹침");

        assertRejected(List.of(row(1, "GET", "/app/rule/api/{id}", "rule"), row(2, "GET", "/app/rule/api/{no}", "rule")),
                "id=2 ", "메서드와 경로가 id=1과 겹침");
        assertThat(build(List.of(row(1, "GET", "/app/rule/api/{id}", "rule"), row(2, "POST", "/app/rule/api/{no}", "rule")))).hasSize(2);

        assertRejected(List.of(serviceRow(1, "rule"), row(2, "GET", "/app/rule/api/x", "rule")), "id=2 ", "섞임 (id=1)");
    }

    @Test
    @DisplayName("오류 문구에는 앞의 20건만 적고 틀린 값은 적지 않음")
    void 오류_문구_길이() {
        List<Api> apis = IntStream.rangeClosed(1, 30).mapToObj(i -> row(i, "GET", "/app/rule/secret\nvalue", "rule")).toList();

        assertThatThrownBy(() -> build(apis)).hasMessageContaining("30건").hasMessageContaining("id=20 ")
                .hasMessageNotContaining("id=21 ").hasMessageNotContaining("secret");
    }

    /* ===== 조회와 반영 ===== */

    @Test
    @DisplayName("잘못된 행이 있으면 교체도 비교도 하지 않음")
    void 잘못된_행이면_반영하지_않음() {
        List<Api> apis = List.of(serviceRow(1, "bond-order"), changed(a -> a.setHttpMethod("FOO")));
        for (String routeSource : List.of(Code.ROUTE_SOURCE_DATABASE, Code.ROUTE_SOURCE_COMPARE)) {
            FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();
            FakeRouteReader routeReader = new FakeRouteReader(List.of());
            RouteDomainService routeDomainService =
                    service(new FakeApiReader(apis), routeReader, routeCacheStore, routeSource, LIMIT);

            assertThatThrownBy(() -> routeDomainService.load().block(LIMIT)).isInstanceOf(DomainException.class);

            assertNotCalled(routeCacheStore);
            assertThat(routeReader.called()).isFalse();
        }
    }

    @Test
    @DisplayName("compare면 비교만 하고 교체하지 않음")
    void 비교만_함() {
        FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();
        FakeRouteReader routeReader = new FakeRouteReader(List.of(fileRoute("bond-order")));

        RouteLoadDomainServiceOutput output = service(new FakeApiReader(List.of(serviceRow(1, "bond-order"))), routeReader,
                routeCacheStore, Code.ROUTE_SOURCE_COMPARE, LIMIT).load().block(LIMIT);

        assertThat(output.getGrid()).hasSize(1);
        assertThat(routeReader.called()).isTrue();
        assertNotCalled(routeCacheStore);
    }

    /* ===== 설정 파일의 라우트와 비교 ===== */

    private static RouteLoadDomainServiceOutput.Row fileRoute(String serviceName) {
        RouteLoadDomainServiceOutput.Row row = new RouteLoadDomainServiceOutput.Row();
        row.setRouteId(serviceName);
        row.setPredicates(List.of("Path=/app/" + serviceName + "/**"));
        row.setFilters(List.of("StripPrefix=2"));
        row.setUri(URI.create("http://" + serviceName + ":8000"));
        return row;
    }

    private static RouteLoadDomainServiceOutput.Row fileRoute(String serviceName, Consumer<RouteLoadDomainServiceOutput.Row> change) {
        RouteLoadDomainServiceOutput.Row row = fileRoute(serviceName);
        change.accept(row);
        return row;
    }

    static Stream<Arguments> differentRoutes() {
        return Stream.of(
                Arguments.of("설정 파일에만 있음", List.of(fileRoute("rule"), fileRoute("common")), "1건: common(설정 파일에만 있음)"),
                Arguments.of("DB에만 있음", List.of(), "1건: rule(DB에만 있음)"),
                Arguments.of("predicate 추가", List.of(fileRoute("rule",
                        row -> row.setPredicates(List.of("Path=/app/rule/**", "Method=GET")))), "1건: rule(predicates 다름)"),
                Arguments.of("이름을 붙여 쓴 predicate", List.of(fileRoute("rule",
                        row -> row.setPredicates(List.of("Path={patterns=/app/rule/**}")))), "1건: rule(predicates 다름)"),
                Arguments.of("filter", List.of(fileRoute("rule", row -> row.setFilters(List.of("StripPrefix=1")))),
                        "1건: rule(filters 다름)"),
                Arguments.of("uri", List.of(fileRoute("rule", row -> row.setUri(URI.create("http://rule:8001")))),
                        "1건: rule(uri 다름)"),
                Arguments.of("여러 항목과 여러 건. id 순서", List.of(fileRoute("a-first"), fileRoute("rule", row -> {
                    row.setPredicates(List.of());
                    row.setFilters(List.of());
                    row.setUri(null);
                })), "2건: a-first(설정 파일에만 있음), rule(predicates filters uri 다름)"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("설정 파일의 라우트와 다르면 1008로 거절하고 id와 다른 항목을 알려 줌")
    @MethodSource("differentRoutes")
    void 설정_파일과_다름(String name, List<RouteLoadDomainServiceOutput.Row> fileRoutes, String message) {
        FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();
        RouteDomainService routeDomainService = service(new FakeApiReader(List.of(serviceRow(1, "rule"))),
                new FakeRouteReader(fileRoutes), routeCacheStore, Code.ROUTE_SOURCE_COMPARE, LIMIT);

        assertThatThrownBy(() -> routeDomainService.load().block(LIMIT))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1008))
                .hasMessageEndingWith("설정 파일의 라우트와 다름 " + message);
        assertNotCalled(routeCacheStore);
    }

    @Test
    @DisplayName("설정 파일에 같은 id가 둘이면 1008로 거절")
    void 설정_파일의_id가_겹침() {
        RouteDomainService routeDomainService = service(new FakeApiReader(List.of(serviceRow(1, "rule"))),
                new FakeRouteReader(List.of(fileRoute("rule"), fileRoute("rule"))), new FakeRouteCacheStore(),
                Code.ROUTE_SOURCE_COMPARE, LIMIT);

        assertThatThrownBy(() -> routeDomainService.load().block(LIMIT)).isInstanceOf(DomainException.class)
                .hasMessageEndingWith("라우트 id가 겹침: rule");
    }

    /* ===== 제한 시간과 스레드 ===== */

    @Test
    @DisplayName("교체가 조회 제한 시간보다 오래 걸려도 끊기지 않고 성공함")
    void 교체는_제한_시간에_걸리지_않음() {
        FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore(1200);

        RouteLoadDomainServiceOutput output = service(new FakeApiReader(List.of(serviceRow(1, "bond-order"))),
                routeCacheStore, Duration.ofMillis(500)).load().block(LIMIT);

        assertThat(output.getGrid()).hasSize(1);
        assertThat(routeCacheStore.replaced()).isEqualTo(output.getGrid());
    }

    @Test
    @DisplayName("조회가 제한 시간을 넘으면 TimeoutException이고 저장소를 부르지 않음")
    void 조회_제한_시간() {
        FakeApiReader apiReader = new FakeApiReader(List.of());
        apiReader.answers(() -> Flux.just(serviceRow(1, "bond-order")).concatWith(Flux.never()));
        FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();

        // block()은 확인된 예외를 RuntimeException으로 감쌈
        assertThatThrownBy(() -> service(apiReader, routeCacheStore, Duration.ofMillis(200)).load().block(LIMIT))
                .hasCauseInstanceOf(TimeoutException.class);

        assertNotCalled(routeCacheStore);
    }

    @Test
    @DisplayName("조회가 막히면 안 되는 스레드에서 끝나도 교체와 비교는 막혀도 되는 스레드에서 함")
    void 반영은_이벤트_루프_밖() {
        FakeApiReader apiReader = new FakeApiReader(List.of());
        AtomicBoolean readInNonBlockingThread = new AtomicBoolean();
        apiReader.answers(() -> Flux.just(serviceRow(1, "bond-order")).publishOn(Schedulers.parallel())
                .doOnComplete(() -> readInNonBlockingThread.set(Schedulers.isInNonBlockingThread())));
        for (String routeSource : List.of(Code.ROUTE_SOURCE_DATABASE, Code.ROUTE_SOURCE_COMPARE)) {
            FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();
            FakeRouteReader routeReader = new FakeRouteReader(List.of(fileRoute("bond-order")));
            readInNonBlockingThread.set(false);

            service(apiReader, routeReader, routeCacheStore, routeSource, LIMIT).load().block(LIMIT);

            assertThat(readInNonBlockingThread).isTrue();
            assertThat(routeReader.called()).isEqualTo(Code.ROUTE_SOURCE_COMPARE.equals(routeSource));
            assertThat(routeCacheStore.replaced() != null).isEqualTo(Code.ROUTE_SOURCE_DATABASE.equals(routeSource));
            assertThat(routeReader.calledInNonBlockingThread()).isFalse();
            assertThat(routeCacheStore.calledInNonBlockingThread()).isFalse();
        }
    }
}
