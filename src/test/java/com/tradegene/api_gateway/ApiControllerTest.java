package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.MockServiceAddressFilter;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;

/** 관리 API로 등록, 수정, 취소하면 다시 띄우지 않고 라우트가 바뀜. 응답과 오류 코드도 봄 (실제 PostgreSQL, Docker가 없으면 건너뜀). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"gateway.admin.enabled=true",
        "gateway.route.source=database", "gateway.route.load-retry-interval=200ms", "gateway.admin.timeout=60s",
        // 첫 연결은 클래스를 읽는 시간까지 더해져, 느린 디스크에서는 10초를 넘기도 함
        "gateway.database.pool.max-acquire-time=40s", "gateway.database.connect-timeout=20s",
        "gateway.database.statement-timeout=20s", "gateway.route.load-timeout=40s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class ApiControllerTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);

    private static MockDownstreamServer downstream;

    @LocalServerPort
    private int port;

    // 30초마다의 재적재가 끼어들지 않게 함. 이 컨텍스트는 다른 테스트가 도는 동안에도 남아 있어 그쪽 로그에도 섞임
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @Autowired
    private RouteUseCase routeUseCase;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private long bondOrderId;

    @TestConfiguration
    static class Config {

        @Bean
        MockServiceAddressFilter mockServiceAddressFilter() {
            return new MockServiceAddressFilter().service("bond-order", downstream.port())
                    .service("rule", downstream.port()).service("portfolio", downstream.port());
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
        downstream = MockDownstreamServer.start().stub("/api/x", Stub.status(200)).stub("/api/y", Stub.status(200));
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    /** bond-order 한 행만 있고 라우트에도 반영된 상태에서 시작함 */
    @BeforeEach
    void reset() {
        sql("TRUNCATE tagw.apis;");
        bondOrderId = Long.parseLong(sql("INSERT INTO tagw.apis (api_identification, api_name, http_method, request_path, service_name,"
                + " cancel_yn) VALUES ('API0000001', '채권 주문', 'ALL', '/app/bond-order/**', 'bond-order', 'N') RETURNING id;"));
        await().atMost(LIMIT).untilAsserted(() -> {
            routeUseCase.reload().block(LIMIT);
            assertThat(call("/app/bond-order/api/x")).isEqualTo(200);
        });
        downstream.clearReceived();
    }

    /* ===== 보조 ===== */

    private static String sql(String sql) {
        return PostgresTestContainer.executeAsOwner(sql);
    }

    private static String wholeTable() {
        return sql("SELECT * FROM tagw.apis ORDER BY id;");
    }

    private WebTestClient client() {
        return WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).responseTimeout(LIMIT).build();
    }

    /** 라우트로 전달되는 요청의 상태 */
    private int call(String path) {
        return client().get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange().expectBody().returnResult().getStatus().value();
    }

    private EntityExchangeResult<String> post(String action, Object body) {
        return client().post().uri("/api/api/" + action)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                // 꾸민 신원 헤더
                .header("employee_number", "E99999").header("user_id", "99999")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body)
                .exchange().expectBody(String.class).returnResult();
    }

    private static Map<String, Object> body(String identification, String httpMethod, String requestPath, String serviceName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("api_identification", identification);
        body.put("api_name", "테스트");
        body.put("http_method", httpMethod);
        body.put("request_path", requestPath);
        body.put("service_name", serviceName);
        return body;
    }

    private static Map<String, Object> ruleBody() {
        return body("API0000002", "ALL", "/app/rule/**", "rule");
    }

    private long register(Map<String, Object> body) throws Exception {
        return assertSuccess(post("register", body), "API0000002", "테스트");
    }

    /** 성공 응답의 모양을 보고 번호를 돌려줌 */
    private long assertSuccess(EntityExchangeResult<String> result, String identification, String name) throws Exception {
        assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(200);
        JsonNode root = objectMapper.readTree(result.getResponseBody());
        assertThat(root.fieldNames()).toIterable().containsExactlyInAnyOrder("status", "content");
        assertThat(root.path("status").asText()).isEqualTo("success");
        JsonNode content = root.path("content");
        assertThat(content.fieldNames()).toIterable().containsExactlyInAnyOrder("api_id", "api_identification", "api_name");
        assertThat(content.path("api_identification").asText()).isEqualTo(identification);
        assertThat(content.path("api_name").asText()).isEqualTo(name);
        assertThat(content.path("api_id").isIntegralNumber()).isTrue();
        return content.path("api_id").asLong();
    }

    private void assertError(EntityExchangeResult<String> result, ErrorInfo errorInfo, String detail) throws Exception {
        assertThat(result.getStatus().value()).as(result.getResponseBody()).isEqualTo(errorInfo.getHttpStatus().value());
        JsonNode content = objectMapper.readTree(result.getResponseBody()).path("content");
        assertThat(content.path("errorCode").asText()).isEqualTo(errorInfo.getCode());
        assertThat(content.path("extraMessage").asText()).isEqualTo(errorInfo.getMessage() + " - " + detail);
    }

    /* ===== 저장하고 라우트에 반영 ===== */

    @Test
    @DisplayName("등록하면 바로 전달되고, 경로를 수정하면 옛 경로는 404, 취소하면 404와 하위 호출 0건. 등록자와 수정자는 헤더가 아니라 토큰의 로그인 아이디")
    void 등록_수정_취소가_바로_반영됨() throws Exception {
        assertThat(call("/app/rule/api/x")).isEqualTo(404);

        long apiId = register(body("API0000002", "GET", "/app/rule/api/x", "rule"));

        assertThat(call("/app/rule/api/x")).isEqualTo(200);
        assertThat(call("/app/rule/api/y")).isEqualTo(404);
        assertThat(sql("SELECT created_by, last_modified_by FROM tagw.apis WHERE id = " + apiId + ";"))
                .isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER + "|" + TestJwtTokens.EMPLOYEE_NUMBER);

        Map<String, Object> modify = body("API0000003", "GET", "/app/rule/api/y", "rule");
        modify.put("api_id", apiId);
        modify.put("api_name", "새 이름");
        // 받지 않는 칸은 무시함
        modify.put("cancel_yn", "Y");
        assertThat(assertSuccess(post("modify", modify), "API0000003", "새 이름")).isEqualTo(apiId);

        assertThat(call("/app/rule/api/x")).isEqualTo(404);
        assertThat(call("/app/rule/api/y")).isEqualTo(200);
        assertThat(sql("SELECT cancel_yn, last_modified_by FROM tagw.apis WHERE id = " + apiId + ";"))
                .isEqualTo("N|" + TestJwtTokens.EMPLOYEE_NUMBER);
        downstream.clearReceived();

        assertThat(assertSuccess(post("cancel", Map.of("api_id", apiId)), "API0000003", "새 이름")).isEqualTo(apiId);

        assertThat(call("/app/rule/api/y")).isEqualTo(404);
        assertThat(downstream.receivedCount()).isZero();
        assertThat(call("/app/bond-order/api/x")).isEqualTo(200);
    }

    @Test
    @DisplayName("저장했으나 라우트에 반영하지 못하면 503·1008이고, DB에는 저장돼 있고, 라우트는 이전 목록 그대로임")
    void 반영_실패_1008() throws Exception {
        // 게이트웨이를 거치지 않고 넣은 틀린 행 때문에 적재가 거절됨
        sql("INSERT INTO tagw.apis (api_identification, api_name, http_method, request_path, service_name, cancel_yn)"
                + " VALUES ('X', '틀린 행', 'ALL', '/app/portfolio/**', 'portfolio', 'N');");

        assertError(post("register", ruleBody()), ErrorInfo.ERROR_1008, "저장했으나 라우트에 반영하지 못함");

        assertThat(sql("SELECT count(*) FROM tagw.apis WHERE service_name = 'rule' AND cancel_yn = 'N';")).isEqualTo("1");
        assertThat(call("/app/rule/api/x")).isEqualTo(404);
        assertThat(call("/app/bond-order/api/x")).isEqualTo(200);
    }

    /* ===== 거절 ===== */

    static Stream<Arguments> inputErrors() {
        return Stream.of(
                Arguments.of("식별자 없음", "register", changed(b -> b.remove("api_identification")), ErrorInfo.ERROR_0001, "라우트 식별자"),
                Arguments.of("이름 없음", "register", changed(b -> b.remove("api_name")), ErrorInfo.ERROR_0001, "라우트 이름"),
                Arguments.of("메서드 null", "register", changed(b -> b.put("http_method", null)), ErrorInfo.ERROR_0001, "HTTP 메서드"),
                Arguments.of("경로 빈 값", "register", changed(b -> b.put("request_path", "")), ErrorInfo.ERROR_0001, "요청 경로"),
                Arguments.of("서비스 없음", "register", changed(b -> b.remove("service_name")), ErrorInfo.ERROR_0001, "서비스 이름"),
                Arguments.of("수정 번호 없음", "modify", ruleBody(), ErrorInfo.ERROR_0001, "라우트 번호"),
                Arguments.of("취소 번호 없음", "cancel", Map.of(), ErrorInfo.ERROR_0001, "라우트 번호"),
                Arguments.of("형식 오류", "register", changed(b -> b.put("http_method", "get")), ErrorInfo.ERROR_0003,
                        "http_method가 ALL이나 표준 메서드가 아님"),
                Arguments.of("깨진 JSON", "register", "{\"api_name\":", ErrorInfo.ERROR_0003, "본문 형식 오류"),
                Arguments.of("숫자 칸의 글자", "cancel", "{\"api_id\":\"abc\"}", ErrorInfo.ERROR_0003, "본문 형식 오류 - api_id"),
                Arguments.of("본문 없음", "cancel", "", ErrorInfo.ERROR_0003, "본문 형식 오류"),
                Arguments.of("이미 있는 경로", "register", body("API0000002", "ALL", "/app/bond-order/**", "bond-order"),
                        ErrorInfo.ERROR_0002, "이미 등록된 API - ALL /app/bond-order/**"),
                Arguments.of("없는 번호", "cancel", Map.of("api_id", 999_999), ErrorInfo.ERROR_0002, "등록되지 않은 API"));
    }

    private static Map<String, Object> changed(Consumer<Map<String, Object>> change) {
        Map<String, Object> body = ruleBody();
        change.accept(body);
        return body;
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("입력이 틀리거나 업무 규칙에 맞지 않으면 모두 400이고 정한 코드와 문구로 답함. 표와 라우트는 그대로임")
    @MethodSource("inputErrors")
    void 거절(String name, String action, Object body, ErrorInfo errorInfo, String detail) throws Exception {
        String before = wholeTable();

        EntityExchangeResult<String> result = post(action, body);

        assertThat(result.getStatus().value()).isEqualTo(400);
        assertError(result, errorInfo, detail);
        assertThat(wholeTable()).isEqualTo(before);
        assertThat(call("/app/bond-order/api/x")).isEqualTo(200);
    }

    @Test
    @DisplayName("마지막 라우트의 취소는 400·0002이고 라우트가 계속 열려 있음")
    void 마지막_라우트_취소() throws Exception {
        assertError(post("cancel", Map.of("api_id", bondOrderId)), ErrorInfo.ERROR_0002, "마지막 API는 취소할 수 없음");

        assertThat(call("/app/bond-order/api/x")).isEqualTo(200);
    }

    @Test
    @DisplayName("토큰이 없으면 401·1001이고 저장하지 않음. GET은 405·1009")
    void 토큰_없음과_다른_메서드() {
        client().post().uri("/api/api/register").contentType(MediaType.APPLICATION_JSON).bodyValue(ruleBody())
                .exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.content.errorCode").isEqualTo("1001");
        client().get().uri("/api/api/register").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange().expectStatus().isEqualTo(405)
                .expectBody().jsonPath("$.content.errorCode").isEqualTo("1009");
        assertThat(sql("SELECT count(*) FROM tagw.apis;")).isEqualTo("1");
    }
}
