package com.tradegene.api_gateway;

import static com.tradegene.api_gateway.support.FakeApiReader.row;
import static com.tradegene.api_gateway.support.FakeApiReader.serviceRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.support.FakeApiReader;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.ReceivedRequest;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.MockServiceAddressFilter;
import com.tradegene.api_gateway.support.TestJwtTokens;

import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.DisposableServer;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.server.HttpServer;

/**
 * DB 목록으로 만든 라우트 테스트 (gateway.route.source=database): 전달·404·재시작 없는 반영, 다시 적재할 때의 실패와 동시성,
 * 지표·접근 로그·CORS가 설정 파일 라우트와 같은지 확인함. DB 조회는 FakeApiReader로 대신함 (실제 DB = RouteFromDatabaseTest).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "gateway.route.source=database")
@ExtendWith(OutputCaptureExtension.class)
class DatabaseRouteTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static final String OK = "{\"status\":\"success\",\"content\":{}}";

    private static final List<Api> INITIAL = List.of(serviceRow(1, "bond-order"), serviceRow(2, "websocket"));

    private static MockDownstreamServer bondOrder;

    private static DisposableServer websocket;

    @LocalServerPort
    private int port;

    // 30초마다의 재적재가 끼어들면 실패 로그 수와 이전 목록 확인이 흔들림
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @Autowired
    private RouteUseCase routeUseCase;

    @Autowired
    private FakeApiReader apiReader;

    @Autowired
    private MockServiceAddressFilter addressFilter;

    @Autowired
    private MeterRegistry meterRegistry;

    private WebTestClient webTestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @TestConfiguration
    static class Config {

        @Bean
        @Primary
        FakeApiReader fakeApiReader() {
            return new FakeApiReader(INITIAL);
        }

        @Bean
        MockServiceAddressFilter mockServiceAddressFilter() {
            return new MockServiceAddressFilter()
                    .service("bond-order", bondOrder.port())
                    .service("rule-query", bondOrder.port())
                    .service("websocket", websocket.port());
        }
    }

    @DynamicPropertySource
    static void downstream(DynamicPropertyRegistry registry) {
        Stub ok = Stub.status(200).header(HttpHeaders.CONTENT_TYPE, "application/json").body(OK.getBytes(StandardCharsets.UTF_8));
        bondOrder = MockDownstreamServer.start()
                .stub("/api/bond-order/detail", ok)
                .stub("/api/bond-order/register", ok)
                .stub("/api/rule/scroll", ok)
                .stub("/api/rule/3", ok)
                .stub("/api/cors", Stub.status(200).header(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://downstream.example"))
                .stub("/api/user/login", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .header(HttpHeaders.SET_COOKIE, "test_token=" + TestJwtTokens.validToken() + "; Path=/; HttpOnly")
                        .body(OK.getBytes(StandardCharsets.UTF_8)));
        websocket = HttpServer.create().host("127.0.0.1").port(0)
                .route(routes -> routes.ws("/socket", (in, out) -> out.sendString(in.receive().asString())))
                .bindNow();
        registry.add("gateway.login.enabled", () -> "true");
        registry.add("gateway.common.url", bondOrder::baseUrl);
        // DB 목록을 쓸 때는 쓰이지 않아야 하는 설정 파일의 라우트
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "from-file");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", bondOrder::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/app/from-file/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].filters[0]", () -> "StripPrefix=2");
    }

    @AfterAll
    static void stopServers() {
        bondOrder.stop();
        websocket.disposeNow();
    }

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(LIMIT).build();
        reload(INITIAL);
        bondOrder.clearReceived();
        addressFilter.clear();
    }

    /* ===== 보조 ===== */

    private void reload(List<Api> apis) {
        apiReader.returns(apis);
        routeUseCase.reload().block(LIMIT);
    }

    private WebTestClient.ResponseSpec call(HttpMethod method, String path) {
        return webTestClient.method(method).uri(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken()).exchange();
    }

    private void assertNotFound(HttpMethod method, String path) {
        int before = bondOrder.receivedCount();
        call(method, path).expectStatus().isNotFound().expectBody().jsonPath("$.content.errorCode").isEqualTo("1003");
        assertThat(bondOrder.receivedCount()).isEqualTo(before);
    }

    /* ===== 전달 ===== */

    @Test
    @DisplayName("ROUTE-001 로그인으로 받은 토큰으로 조회와 주문이 앞 두 칸을 뗀 경로로 1건씩 전달되고 신원 헤더가 교체됨")
    void 등록한_경로_전달() throws Exception {
        byte[] login = webTestClient.post().uri("/api/user/login")
                .bodyValue(Map.of("user_defined_field", TestJwtTokens.EMPLOYEE_NUMBER, "password", "test-only-password"))
                .exchange().expectStatus().isOk().expectBody().returnResult().getResponseBodyContent();
        String token = objectMapper.readTree(login).path("content").path("access_token").asText();
        bondOrder.clearReceived();

        webTestClient.get().uri("/app/bond-order/api/bond-order/detail?id=3")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).header("user_id", "1")
                .exchange().expectStatus().isOk().expectBody(String.class).isEqualTo(OK);
        webTestClient.post().uri("/app/bond-order/api/bond-order/register")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).bodyValue(Map.of("quantity", 1))
                .exchange().expectStatus().isOk();

        assertThat(bondOrder.receivedRequests()).extracting(ReceivedRequest::method, ReceivedRequest::path, ReceivedRequest::query)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("GET", "/api/bond-order/detail", "id=3"),
                        org.assertj.core.groups.Tuple.tuple("POST", "/api/bond-order/register", null));
        assertThat(bondOrder.receivedRequests()).allSatisfy(received -> {
            assertThat(received.headers().get("user_id")).containsExactly(TestJwtTokens.USER_ID);
            assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
        });
    }

    @Test
    @DisplayName("ROUTE-002 등록하지 않은 경로와 설정 파일에만 있는 경로는 404·1003, 하위 0건. 토큰 없음은 401")
    void 등록하지_않은_경로() {
        assertNotFound(HttpMethod.GET, "/app/no-such-service/api/x");
        assertNotFound(HttpMethod.GET, "/app/from-file/api/bond-order/detail");
        assertNotFound(HttpMethod.GET, "/other");
        webTestClient.get().uri("/app/bond-order/api/bond-order/detail").exchange().expectStatus().isUnauthorized();
        assertThat(bondOrder.receivedCount()).isZero();
    }

    @Test
    @DisplayName("ROUTE-003 등록하고 다시 적재하면 재시작 없이 다음 요청부터 전달되고, 취소하면 404")
    void 다시_적재하면_반영() {
        assertNotFound(HttpMethod.GET, "/app/rule-query/api/rule/scroll");

        reload(List.of(serviceRow(1, "bond-order"), serviceRow(3, "rule-query")));
        call(HttpMethod.GET, "/app/rule-query/api/rule/scroll").expectStatus().isOk();

        reload(List.of(serviceRow(1, "bond-order")));
        assertNotFound(HttpMethod.GET, "/app/rule-query/api/rule/scroll");
    }

    @Test
    @DisplayName("API 단위: /scroll과 /{id}가 함께 있으면 넣은 순서와 관계없이 /scroll로 가고, 등록하지 않은 메서드는 404")
    void API_단위_라우트() {
        Api detail = row(3, "GET", "/app/rule-query/api/rule/{id}", "rule-query");
        Api scroll = row(4, "GET", "/app/rule-query/api/rule/scroll", "rule-query");
        for (List<Api> apis : List.of(List.of(detail, scroll), List.of(scroll, detail))) {
            reload(apis);
            addressFilter.clear();
            call(HttpMethod.GET, "/app/rule-query/api/rule/scroll").expectStatus().isOk();
            call(HttpMethod.GET, "/app/rule-query/api/rule/3").expectStatus().isOk();
            assertThat(addressFilter.routeIds()).containsExactly("rule-query.API0000004", "rule-query.API0000003");
        }
        assertNotFound(HttpMethod.POST, "/app/rule-query/api/rule/scroll");
    }

    /* ===== 다시 적재할 때의 실패와 동시성 ===== */

    @Test
    @DisplayName("다시 적재하다 DB 오류·잘못된 행·빈 목록이면 이전 목록으로 계속 전달하고 준비 상태도 UP, 이유는 ERROR 로그 한 줄")
    void 적재_실패는_이전_목록_유지(CapturedOutput output) {
        apiReader.fails(new DataAccessResourceFailureException("연결 실패", new java.net.ConnectException("test-refused")));
        assertThatThrownBy(() -> routeUseCase.reload().block(LIMIT)).isInstanceOf(DataAccessResourceFailureException.class);
        assertStillServing();

        apiReader.returns(List.of(serviceRow(1, "bond-order"), row(9, "GET", "/api/user/login", "bond-order")));
        assertThatThrownBy(() -> routeUseCase.reload().block(LIMIT)).isInstanceOf(DomainException.class);
        assertStillServing();

        apiReader.returns(List.of());
        assertThatThrownBy(() -> routeUseCase.reload().block(LIMIT)).isInstanceOf(DomainException.class);
        assertStillServing();

        List<String> errors = output.getAll().lines().filter(line -> line.contains("라우트 적재 실패")).toList();
        assertThat(errors).hasSize(3).allMatch(line -> line.contains("[ERROR]"));
        assertThat(errors.get(0)).contains("test-refused");
        assertThat(errors.get(1)).contains("id=9 request_path");
        assertThat(errors.get(2)).contains("등록된 API가 없음");
    }

    private void assertStillServing() {
        call(HttpMethod.GET, "/app/bond-order/api/bond-order/detail").expectStatus().isOk();
        webTestClient.get().uri("/metrics/health/readiness").exchange().expectStatus().isOk();
    }

    @Test
    @DisplayName("먼저 부른 적재의 조회가 늦게 끝나도 나중에 저장한 값이 남음 (차례로 실행)")
    void 겹친_적재() {
        AtomicReference<List<Api>> table = new AtomicReference<>(List.of(serviceRow(1, "bond-order")));
        AtomicBoolean first = new AtomicBoolean(true);
        apiReader.answers(() -> {
            List<Api> read = table.get();
            return Flux.fromIterable(read).delaySequence(first.getAndSet(false) ? Duration.ofMillis(500) : Duration.ZERO);
        });

        Mono<Void> older = routeUseCase.reload().cache();
        older.subscribe();
        table.set(List.of(serviceRow(1, "bond-order"), serviceRow(3, "rule-query")));
        routeUseCase.reload().block(LIMIT);
        older.block(LIMIT);

        call(HttpMethod.GET, "/app/rule-query/api/rule/scroll").expectStatus().isOk();
    }

    @Test
    @DisplayName("부른 쪽이 취소해도 시작한 적재는 끝까지 하고, 앞 적재가 실패해도 다음 적재는 됨")
    void 취소와_앞_적재_실패() {
        apiReader.answers(() -> Flux.just(serviceRow(3, "rule-query")).delaySequence(Duration.ofMillis(200)));
        Disposable cancelled = routeUseCase.reload().subscribe();
        cancelled.dispose();
        await().atMost(LIMIT).untilAsserted(() -> assertThat(statusOf("/app/rule-query/api/rule/scroll")).isEqualTo(200));

        apiReader.fails(new IllegalStateException("test"));
        assertThatThrownBy(() -> routeUseCase.reload().block(LIMIT)).isInstanceOf(IllegalStateException.class);
        reload(INITIAL);
        assertThat(statusOf("/app/rule-query/api/rule/scroll")).isEqualTo(404);
    }

    private int statusOf(String path) {
        return call(HttpMethod.GET, path).expectBody().returnResult().getStatus().value();
    }

    @Test
    @DisplayName("요청을 계속 보내면서 100번 다시 적재해도 모두 200")
    void 적재_중_요청() throws Exception {
        AtomicBoolean stop = new AtomicBoolean();
        ExecutorService callers = Executors.newFixedThreadPool(4);
        try {
            List<Future<List<Integer>>> results = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                results.add(callers.submit(() -> {
                    List<Integer> statuses = new ArrayList<>();
                    while (!stop.get()) {
                        statuses.add(statusOf("/app/bond-order/api/bond-order/detail"));
                    }
                    return statuses;
                }));
            }
            for (int i = 0; i < 100; i++) {
                reload(i % 2 == 0 ? List.of(serviceRow(1, "bond-order"), serviceRow(3, "rule-query")) : INITIAL);
            }
            stop.set(true);
            for (Future<List<Integer>> result : results) {
                assertThat(result.get()).isNotEmpty().containsOnly(200);
            }
        } finally {
            stop.set(true);
            callers.shutdownNow();
        }
    }

    @Test
    @DisplayName("웹소켓: DB 라우트로 연결되고, 연결된 뒤 그 행을 취소하고 다시 적재해도 메시지가 계속 오감")
    void 웹소켓() {
        Sinks.Many<String> outgoing = Sinks.many().unicast().onBackpressureBuffer();
        Queue<String> received = new ConcurrentLinkedQueue<>();
        Disposable connection = HttpClient.create()
                .headers(headers -> headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken()))
                .websocket()
                .uri("ws://127.0.0.1:" + port + "/app/websocket/socket")
                .handle((in, out) -> out.sendString(outgoing.asFlux()).then().and(in.receive().asString().doOnNext(received::add)))
                .subscribe();
        try {
            outgoing.tryEmitNext("a");
            await().atMost(LIMIT).until(() -> received.contains("a"));

            reload(List.of(serviceRow(1, "bond-order")));
            assertNotFound(HttpMethod.GET, "/app/websocket/socket");
            outgoing.tryEmitNext("b");
            await().atMost(LIMIT).until(() -> received.contains("b"));
        } finally {
            connection.dispose();
        }
    }

    /* ===== 지표·접근 로그·CORS ===== */

    @Test
    @DisplayName("지표와 접근 로그의 라우트 이름은 서비스 이름, 주소 태그는 http://<서비스>:8000 (설정 파일 라우트와 같음)")
    void 지표와_접근_로그(CapturedOutput output) {
        call(HttpMethod.GET, "/app/bond-order/api/bond-order/detail").expectStatus().isOk();

        await().atMost(LIMIT).untilAsserted(() -> assertThat(output.getAll())
                .contains("uri=/app/bond-order/api/bond-order/detail route=bond-order status=200 "));
        assertThat(meterRegistry.get("api-gateway.requests").tag("route", "bond-order").tag("status", "200").timer().count()).isPositive();
        assertThat(meterRegistry.get("spring.cloud.gateway.requests").tag("routeId", "bond-order")
                .tag("routeUri", "http://bond-order:8000").tag("httpStatusCode", "200").timer().count()).isPositive();
        assertThat(meterRegistry.get("spring.cloud.gateway.routes.count").gauge().value()).isEqualTo(INITIAL.size());
    }

    @Test
    @DisplayName("하위 서비스가 CORS 헤더를 붙여도 게이트웨이 값 하나만 남음 (default-filters가 DB 라우트에도 붙음)")
    void CORS_중복_제거() {
        webTestClient.get().uri("/app/bond-order/api/cors")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .header(HttpHeaders.ORIGIN, "http://screen.example")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://screen.example");
    }
}
