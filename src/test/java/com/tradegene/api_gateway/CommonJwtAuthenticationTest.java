package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.ReceivedRequest;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * common JWT 인증 테스트 (P3-1): 전달 라우트에 걸린 인증 필터가 자격 증명 출처(ADR-011)·서명·알고리즘·클레임을 검증하고,
 * 통과하면 신원 헤더(user_id·employee_number)를 검증 값으로 바꿔 하위 서비스(목 서버)로 보내는지,
 * 실패하면 401·1001이고 하위 서비스로 넘어가지 않는지 확인함.
 * 토큰은 모두 테스트 안의 가짜 키로 만듦 (support.TestJwtTokens). 신원 헤더 위조는 이 로컬 테스트로만 확인함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class CommonJwtAuthenticationTest {

    private static final String PATH = "/mock/items";

    private static final String BODY = "{\"status\":\"success\",\"content\":{}}";

    private static MockDownstreamServer mockDownstream;

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void mockRoute(DynamicPropertyRegistry registry) {
        mockDownstream = MockDownstreamServer.start()
                .stub(PATH, Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body(BODY.getBytes(StandardCharsets.UTF_8)));

        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "jwt-test-mock");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", mockDownstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
    }

    @AfterAll
    static void stopMockDownstream() {
        if (mockDownstream != null) {
            mockDownstream.stop();
        }
    }

    @BeforeEach
    void bindToServer() {
        webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
        mockDownstream.clearReceived();
    }

    /* ===== 보조 ===== */

    private EntityExchangeResult<byte[]> get(Consumer<HttpHeaders> headers) {
        return webTestClient.get().uri(PATH)
                .headers(headers)
                .exchange()
                .expectBody()
                .returnResult();
    }

    /** 통과: 200·하위 응답 본문 그대로, 하위 서비스가 1건 받음. 하위가 받은 요청을 돌려줌. */
    private ReceivedRequest assertForwarded(EntityExchangeResult<byte[]> result) {
        assertThat(result.getStatus().value()).as("상태 (응답 본문 %s)", body(result)).isEqualTo(200);
        assertThat(body(result)).isEqualTo(BODY);
        assertThat(mockDownstream.receivedCount()).isEqualTo(1);
        return mockDownstream.receivedRequests().get(0);
    }

    /** 거절: 401·공통 응답 형식 오류 1001, 하위 서비스 호출 0건. */
    private void assertRejected1001(EntityExchangeResult<byte[]> result) throws Exception {
        assertThat(result.getStatus().value()).as("상태 (목 서버가 받은 요청 %s)", mockDownstream.receivedRequests())
                .isEqualTo(401);
        JsonNode root = objectMapper.readTree(result.getResponseBodyContent());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo("1001");
        assertThat(mockDownstream.receivedCount()).isZero();
    }

    private static String body(EntityExchangeResult<byte[]> result) {
        byte[] content = result.getResponseBodyContent();
        return content == null ? null : new String(content, StandardCharsets.UTF_8);
    }

    private static Consumer<HttpHeaders> bearer(String token) {
        return headers -> headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static Consumer<HttpHeaders> cookie(String cookieHeader) {
        return headers -> headers.add(HttpHeaders.COOKIE, cookieHeader);
    }

    /** 하위 서비스가 받은 신원 헤더가 검증 값 1개씩인지. */
    private static void assertVerifiedIdentity(ReceivedRequest received) {
        assertThat(received.headers().get("user_id")).containsExactly(TestJwtTokens.USER_ID);
        assertThat(received.headers().get("employee_number")).containsExactly(TestJwtTokens.EMPLOYEE_NUMBER);
    }

    /**
     * 하위가 받은 Cookie 헤더가 한 줄이고 쿠키 목록이 기대와 같은지. 게이트웨이가 파싱 결과로 Cookie 헤더를 다시 만들어
     * 이름이 다른 쿠키 사이 순서는 보장하지 않으므로 순서는 보지 않음.
     */
    private static void assertForwardedCookies(ReceivedRequest received, String... expectedPairs) {
        List<String> cookieHeaders = received.headers().get(HttpHeaders.COOKIE);
        assertThat(cookieHeaders).as("하위 Cookie 헤더").hasSize(1);
        assertThat(cookieHeaders.get(0).split("; ")).containsExactlyInAnyOrder(expectedPairs);
    }

    /* ===== 통과 ===== */

    @Test
    @DisplayName("AUTH-001 유효한 Bearer 토큰은 통과하고, 하위 요청에서 신원 헤더는 검증 값으로 바뀌며 Authorization·test_token은 빠지고 다른 쿠키는 남음")
    void AUTH_001_유효한_Bearer_통과() {
        String token = TestJwtTokens.validToken();

        ReceivedRequest received = assertForwarded(get(bearer(token)
                .andThen(cookie("keep_a=1; test_token=" + token + "; keep_b=2"))));

        assertVerifiedIdentity(received);
        assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
        assertForwardedCookies(received, "keep_a=1", "keep_b=2");
    }

    @Test
    @DisplayName("Bearer 없이 test_token 쿠키만 있으면 그 토큰으로 통과하고, 하위 요청에 Cookie 헤더가 남지 않음 (다른 쿠키 없음)")
    void test_token_쿠키만_통과() {
        ReceivedRequest received = assertForwarded(get(cookie("test_token=" + TestJwtTokens.validToken())));

        assertVerifiedIdentity(received);
        assertThat(received.headers().containsKey(HttpHeaders.COOKIE)).isFalse();
        assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
    }

    @Test
    @DisplayName("AUTH-010a 유효한 Bearer와 test_token·jwt_token이 함께 오면 Bearer로 통과하고 두 쿠키 모두 하위 요청에서 빠짐")
    void AUTH_010a_유효한_Bearer와_두_쿠키_통과() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())
                .andThen(cookie("test_token=x; jwt_token=y; keep=1"))));

        assertVerifiedIdentity(received);
        assertThat(received.headers().get(HttpHeaders.COOKIE)).containsExactly("keep=1");
    }

    @Test
    @DisplayName("유효한 Bearer와 검증에 실패할 test_token이 함께 오면 Bearer만 보고 통과함")
    void 유효한_Bearer와_무효_쿠키_통과() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())
                .andThen(cookie("test_token=" + TestJwtTokens.signedWithOtherKey()))));

        assertVerifiedIdentity(received);
        assertThat(received.headers().containsKey(HttpHeaders.COOKIE)).isFalse();
    }

    /* ===== 신원 헤더 교체 (AUTH-009·019) ===== */

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("Connection 헤더에 무엇을 적어도 신원 헤더, 작업 대상 헤더, trace_id는 하위까지 감 (라이브러리는 Connection에 적힌 이름의 헤더를 지움)")
    @ValueSource(strings = {
            "user_id, employee_number, trace_id, entity_id, portfolio_id",
            "keep-alive, USER_ID, Employee_Number, Trace_Id, ENTITY_ID, Portfolio_Id",
            "\"x, user_id\", \"y, employee_number, trace_id\", \"entity_id\", \"z, portfolio_id\"",
            "close"})
    void Connection에_적은_헤더_유지(String connection) {
        EntityExchangeResult<byte[]> result = get(bearer(TestJwtTokens.validToken()).andThen(headers -> {
            headers.set(HttpHeaders.CONNECTION, connection);
            headers.set("entity_id", "11");
            headers.set("portfolio_id", "22");
        }));

        ReceivedRequest received = assertForwarded(result);
        assertVerifiedIdentity(received);
        assertThat(received.headers().get("trace_id"))
                .containsExactly(result.getResponseHeaders().getFirst("trace_id"));
        assertThat(received.headers().get("entity_id")).containsExactly("11");
        assertThat(received.headers().get("portfolio_id")).containsExactly("22");
    }

    @Test
    @DisplayName("AUTH-009 밖에서 넣은 user_id·USER_ID·employee_number(중복 포함)는 지워지고 검증 값 1개씩만 하위로 감")
    void AUTH_009_위조_신원_헤더_교체() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken()).andThen(headers -> {
            headers.add("user_id", "1");
            headers.add("user_id", "2");
            headers.add("USER_ID", "3");
            headers.add("employee_number", "FORGED1");
            headers.add("Employee_Number", "FORGED2");
        })));

        assertVerifiedIdentity(received);
    }

    @Test
    @DisplayName("AUTH-019 entity_id·portfolio_id는 들어온 값 그대로 하위로 감")
    void AUTH_019_작업_대상_헤더_유지() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken()).andThen(headers -> {
            headers.add("entity_id", "7");
            headers.add("portfolio_id", "88");
        })));

        assertThat(received.headers().get("entity_id")).containsExactly("7");
        assertThat(received.headers().get("portfolio_id")).containsExactly("88");
        assertVerifiedIdentity(received);
    }

    /* ===== 쿠키 제거와 쿠키 파싱 기준 (R1) ===== */

    static Stream<Arguments> oddCookieSeparators() {
        return Stream.of(
                // 실행으로 관찰한 쿠키 파서 동작: 구분자(;) 뒤의 쉼표는 건너뛰어 test_token으로 읽음 → Bearer 없어도 통과(200).
                // ;가 없는 쉼표는 구분자가 아니라 a 값의 일부가 되고, 쉼표가 든 값은 잘못된 값이라 쿠키를 버림 → Bearer 없으면 401
                Arguments.of("Bearer 있음, 세미콜론 뒤 쉼표", true, "a=1;,test_token=%s", 200),
                Arguments.of("Bearer 있음, 쉼표 구분", true, "a=1,test_token=%s", 200),
                Arguments.of("Bearer 있음, 쉼표·공백 구분", true, "a=1, test_token=%s", 200),
                Arguments.of("Bearer 없음, 세미콜론 뒤 쉼표", false, "a=1;,test_token=%s", 200),
                Arguments.of("Bearer 없음, 쉼표 구분", false, "a=1,test_token=%s", 401),
                Arguments.of("Bearer 없음, 쉼표·공백 구분", false, "a=1, test_token=%s", 401));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("구분자가 이상한 Cookie 헤더(쉼표 등)에 든 test_token도 하위 요청의 Cookie 헤더 원문에 남지 않음")
    @MethodSource("oddCookieSeparators")
    void 이상한_구분자_쿠키_토큰_제거(String caseName, boolean withBearer, String cookieFormat, int expectedStatus) {
        String token = TestJwtTokens.validToken();
        Consumer<HttpHeaders> headers = cookie(String.format(cookieFormat, token));
        if (withBearer) {
            headers = bearer(TestJwtTokens.validToken()).andThen(headers);
        }

        EntityExchangeResult<byte[]> result = get(headers);

        // 통과(200)든 거절(401)이든 하위로 토큰이 가지 않아야 함
        assertThat(result.getStatus().value()).as("상태").isEqualTo(expectedStatus);
        // 401이면 하위 호출 0건, 200이면 1건
        assertThat(mockDownstream.receivedCount()).as("하위 호출 건수").isEqualTo(expectedStatus == 200 ? 1 : 0);
        for (ReceivedRequest received : mockDownstream.receivedRequests()) {
            List<String> cookies = received.headers().get(HttpHeaders.COOKIE);
            if (cookies != null) {
                assertThat(String.join("\n", cookies)).as("하위 Cookie 헤더").doesNotContain(token).doesNotContain("test_token");
            }
            assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
        }
    }

    /** 하위가 받은 요청의 어떤 헤더 값에도 토큰 문자열이 없는지. */
    private static void assertNoTokenDownstream(String token) {
        for (ReceivedRequest received : mockDownstream.receivedRequests()) {
            received.headers().forEach((name, values) -> assertThat(String.join("\n", values))
                    .as("하위 헤더 %s", name).doesNotContain(token));
        }
    }

    @Test
    @DisplayName("관찰 고정: Bearer 통과 때 따옴표로 감싼 다른 쿠키 값(keep=\"x\")이 하위 Cookie 헤더에 어떤 모양으로 가는지")
    void 따옴표_값_다른_쿠키_전달_모양() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())
                .andThen(cookie("keep=\"x\"; other=1"))));

        assertForwardedCookies(received, "keep=x", "other=1");
    }

    @Test
    @DisplayName("Bearer 통과 때 따옴표로 감싼 test_token(\"<토큰>\")도 하위 요청 어디에도 토큰이 남지 않음")
    void 따옴표_test_token_Bearer_있음_제거() {
        String cookieToken = TestJwtTokens.validToken();

        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())
                .andThen(cookie("keep=1; test_token=\"" + cookieToken + "\""))));

        assertForwardedCookies(received, "keep=1");
        assertNoTokenDownstream(cookieToken);
    }

    @Test
    @DisplayName("관찰 고정: Bearer 없이 따옴표로 감싼 유효한 test_token은 따옴표를 벗긴 값으로 검증되어 통과하고, 하위 요청 어디에도 토큰이 남지 않음")
    void 따옴표_test_token_Bearer_없음() {
        String cookieToken = TestJwtTokens.validToken();

        ReceivedRequest received = assertForwarded(get(cookie("test_token=\"" + cookieToken + "\"")));

        assertVerifiedIdentity(received);
        assertThat(received.headers().containsKey(HttpHeaders.COOKIE)).isFalse();
        assertNoTokenDownstream(cookieToken);
    }

    @Test
    @DisplayName("Bearer 통과 때 이름의 대소문자만 다른 쿠키(TEST_TOKEN)는 자격 증명 쿠키가 아니므로 하위로 그대로 감")
    void 대소문자만_다른_쿠키_유지() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())
                .andThen(cookie("TEST_TOKEN=x; keep=1"))));

        assertForwardedCookies(received, "TEST_TOKEN=x", "keep=1");
    }

    @Test
    @DisplayName("Cookie 헤더가 여러 줄이어도 자격 증명 쿠키만 빠지고 나머지는 한 줄로 남음")
    void 여러_Cookie_헤더_다른_쿠키_유지() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())
                .andThen(cookie("keep_a=1; test_token=x"))
                .andThen(cookie("jwt_token=y; keep_b=2"))));

        assertForwardedCookies(received, "keep_a=1", "keep_b=2");
    }

    @Test
    @DisplayName("userId 앞자리 0(\"007\")은 하위 user_id 헤더에 숫자 값(7)으로 감")
    void userId_앞자리_0_정규화() {
        String token = TestJwtTokens.hs512(claimsWith("userId", "007"), TestJwtTokens.EMPLOYEE_NUMBER,
                Instant.now().plus(Duration.ofHours(1)));

        ReceivedRequest received = assertForwarded(get(bearer(token)));

        assertThat(received.headers().get("user_id")).containsExactly("7");
    }

    @Test
    @DisplayName("관찰: 게이트웨이 라우트에서 난 401 응답에 CORS 헤더(Allow-Origin·Allow-Credentials)가 붙는지")
    void 인증_실패_401_CORS_헤더() throws Exception {
        String origin = "http://screen.example";
        EntityExchangeResult<byte[]> result = get(headers -> headers.add(HttpHeaders.ORIGIN, origin));

        assertRejected1001(result);
        assertThat(result.getResponseHeaders().get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).containsExactly(origin);
        assertThat(result.getResponseHeaders().get(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).containsExactly("true");
    }

    /* ===== 거절: 토큰 없음·만료·서명·알고리즘 ===== */

    @Test
    @DisplayName("AUTH-005 Authorization·쿠키 모두 없으면 401·1001, 하위 호출 0건")
    void AUTH_005_자격_증명_없음_거절() throws Exception {
        assertRejected1001(get(headers -> { }));
    }

    @Test
    @DisplayName("AUTH-003 만료된 토큰은 401·1001 (시각 오차 허용 0)")
    void AUTH_003_만료_거절() throws Exception {
        String expired = TestJwtTokens.hs512(TestJwtTokens.commonClaims(), TestJwtTokens.EMPLOYEE_NUMBER,
                Instant.now().minusSeconds(1));

        assertRejected1001(get(bearer(expired)));
    }

    static Stream<Arguments> badSignatures() {
        return Stream.of(
                Arguments.of("다른 키로 서명", TestJwtTokens.signedWithOtherKey()),
                Arguments.of("서명 칸 변조", TestJwtTokens.tamperedSignature()),
                Arguments.of("본문 변조(원래 서명 유지)", TestJwtTokens.tamperedPayload()),
                Arguments.of("JWT 형식 아님", "not-a-jwt"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("AUTH-004 서명이 맞지 않거나 형식이 틀린 토큰은 401·1001")
    @MethodSource("badSignatures")
    void AUTH_004_서명_불일치_거절(String caseName, String token) throws Exception {
        assertRejected1001(get(bearer(token)));
    }

    static Stream<Arguments> disallowedAlgorithms() {
        return Stream.of(
                Arguments.of("alg none", TestJwtTokens.algNone()),
                Arguments.of("HS256 (같은 키 바이트)", TestJwtTokens.hs256WithSameKey()),
                Arguments.of("RS256", TestJwtTokens.rs256()));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("AUTH-008 HS512가 아닌 알고리즘(none·같은 키 HS256·RS256)은 헤더 alg를 믿지 않고 401·1001")
    @MethodSource("disallowedAlgorithms")
    void AUTH_008_허용하지_않는_알고리즘_거절(String caseName, String token) throws Exception {
        assertRejected1001(get(bearer(token)));
    }

    /* ===== 거절: 클레임 ===== */

    static Stream<Arguments> badClaims() {
        Instant future = Instant.now().plus(Duration.ofHours(1));
        String employee = TestJwtTokens.EMPLOYEE_NUMBER;
        return Stream.of(
                Arguments.of("exp 없음", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), employee, null)),
                Arguments.of("sub 없음", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), null, future)),
                Arguments.of("sub 빈 문자열", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "", future)),
                Arguments.of("sub 제어 문자(CRLF)", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "E1\r\nX: y", future)),
                Arguments.of("userId 없음", TestJwtTokens.hs512(claimsWith("userId", null), employee, future)),
                Arguments.of("userId 숫자 아님", TestJwtTokens.hs512(claimsWith("userId", "abc"), employee, future)),
                Arguments.of("userId 0", TestJwtTokens.hs512(claimsWith("userId", "0"), employee, future)),
                Arguments.of("userId 음수", TestJwtTokens.hs512(claimsWith("userId", "-1"), employee, future)),
                Arguments.of("userId long 범위 밖", TestJwtTokens.hs512(
                        claimsWith("userId", BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE).toString()), employee, future)),
                Arguments.of("userId 문자열 아님(JSON 숫자)", TestJwtTokens.hs512(claimsWith("userId", 42), employee, future)),
                Arguments.of("iss 있음", TestJwtTokens.hs512(claimsWith("iss", "auth"), employee, future)),
                Arguments.of("zip 헤더(DEFLATE 압축)", TestJwtTokens.compressed()));
    }

    private static Map<String, Object> claimsWith(String name, Object value) {
        Map<String, Object> claims = TestJwtTokens.commonClaims();
        if (value == null) {
            claims.remove(name);
        } else {
            claims.put(name, value);
        }
        return claims;
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("클레임·헤더 규칙(exp 필수·sub·userId·iss 없음·zip 없음)에 어긋난 토큰은 401·1001")
    @MethodSource("badClaims")
    void 클레임_규칙_위반_거절(String caseName, String token) throws Exception {
        assertRejected1001(get(bearer(token)));
    }

    /* ===== 거절: 자격 증명 출처 (ADR-011) ===== */

    static Stream<Arguments> badCredentialSources() {
        String valid = TestJwtTokens.validToken();
        String invalid = TestJwtTokens.signedWithOtherKey();
        return Stream.of(
                Arguments.of("검증 실패 Bearer + 유효한 test_token (쿠키로 다시 시도 안 함)",
                        bearer(invalid).andThen(cookie("test_token=" + valid))),
                Arguments.of("Basic + 유효한 test_token",
                        (Consumer<HttpHeaders>) headers -> {
                            headers.add(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz");
                            headers.add(HttpHeaders.COOKIE, "test_token=" + valid);
                        }),
                Arguments.of("빈 Bearer + 유효한 test_token",
                        (Consumer<HttpHeaders>) headers -> {
                            headers.add(HttpHeaders.AUTHORIZATION, "Bearer ");
                            headers.add(HttpHeaders.COOKIE, "test_token=" + valid);
                        }),
                Arguments.of("소문자 bearer + 유효한 test_token",
                        (Consumer<HttpHeaders>) headers -> {
                            headers.add(HttpHeaders.AUTHORIZATION, "bearer " + valid);
                            headers.add(HttpHeaders.COOKIE, "test_token=" + valid);
                        }),
                Arguments.of("빈 Authorization + 유효한 test_token",
                        (Consumer<HttpHeaders>) headers -> {
                            headers.add(HttpHeaders.AUTHORIZATION, "");
                            headers.add(HttpHeaders.COOKIE, "test_token=" + valid);
                        }),
                Arguments.of("AUTH-010b test_token·jwt_token 함께",
                        cookie("test_token=" + valid + "; jwt_token=" + valid)),
                Arguments.of("jwt_token에 common 토큰 (auth 규칙으로 검증되어 거절)",
                        cookie("jwt_token=" + valid)),
                Arguments.of("Authorization 2개 (둘 다 유효)",
                        (Consumer<HttpHeaders>) headers -> {
                            headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + valid);
                            headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + valid);
                        }),
                Arguments.of("test_token 2개 (한 Cookie 헤더, 둘 다 유효)",
                        cookie("test_token=" + valid + "; test_token=" + valid)),
                Arguments.of("test_token 2개 (Cookie 헤더 2줄, 둘 다 유효)",
                        cookie("test_token=" + valid).andThen(cookie("test_token=" + valid))),
                Arguments.of("빈 test_token", cookie("test_token=")));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("ADR-011 자격 증명 출처 규칙에 어긋나면 401·1001이고 하위 호출 0건")
    @MethodSource("badCredentialSources")
    void 자격_증명_출처_규칙_위반_거절(String caseName, Consumer<HttpHeaders> headers) throws Exception {
        assertRejected1001(get(headers));
    }

    /* ===== 로그 ===== */

    @Test
    @DisplayName("통과·거절 모두 로그에 토큰 문자열이 남지 않음")
    void 로그에_토큰_없음(CapturedOutput output) throws Exception {
        String valid = TestJwtTokens.validToken();
        String invalid = TestJwtTokens.signedWithOtherKey();

        assertForwarded(get(bearer(valid)));
        mockDownstream.clearReceived();
        assertRejected1001(get(bearer(invalid)));
        mockDownstream.clearReceived();
        assertRejected1001(get(cookie("test_token=" + invalid + "; jwt_token=" + valid)));

        assertThat(output.getAll()).doesNotContain(valid).doesNotContain(invalid)
                .doesNotContain(TestJwtTokens.TEST_SECRET);
        // 거절 로그 자체는 남음 (토큰 없이 코드만)
        assertThat(output.getOut().lines().filter(line -> line.contains("요청 거절") && line.contains("errorCode=1001")))
                .hasSizeGreaterThanOrEqualTo(2);
    }
}
