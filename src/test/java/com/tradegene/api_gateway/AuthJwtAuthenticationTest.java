package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.springframework.beans.factory.annotation.Autowired;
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
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.service.AuthenticationDomainService;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.ReceivedRequest;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

import io.jsonwebtoken.SignatureAlgorithm;

/**
 * auth JWT 인증·자격 증명 출처 테스트 (P3-2): jwt_token 쿠키·Bearer로 온 auth 토큰을 auth 규칙(HS256만·iss = 기대 발급자·
 * sub = 0보다 큰 숫자·exp 필수)으로 검증하고, 발급처를 섞은 토큰(AUTH-007)·출처 규칙(AUTH-010) 위반은 401·1001이며
 * 하위 서비스로 넘어가지 않는지 확인함. 로그인 아이디 조회(P3-3) 전이라 검증을 통과한 auth 토큰도 필터가 401로 거절함 → HTTP로는
 * 통과 경로를 볼 수 없고, auth 경로가 실제로 검증에 성공하는지는 같은 컨텍스트의 AuthenticationDomainService를 직접 불러 확인함.
 * 같은 이유로 P3-3 전에는 jwt_token 거절 테스트의 HTTP 401이 D4 때문일 수 있으므로, 거절 사유(검증 규칙) 증명은
 * 같은 토큰을 AuthenticationDomainService에 넣어 1001로 거절되는지 보는 확인이 함.
 * 토큰은 모두 테스트 안의 가짜 키로 만듦 (support.TestJwtTokens, common·auth 가짜 키는 서로 다름).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class AuthJwtAuthenticationTest {

    private static final String PATH = "/mock/items";

    private static final String BODY = "{\"status\":\"success\",\"content\":{}}";

    private static MockDownstreamServer mockDownstream;

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    @Autowired
    private AuthenticationDomainService authenticationDomainService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void mockRoute(DynamicPropertyRegistry registry) {
        mockDownstream = MockDownstreamServer.start()
                .stub(PATH, Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body(BODY.getBytes(StandardCharsets.UTF_8)));

        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "auth-jwt-test-mock");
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

    private static Instant future() {
        return Instant.now().plus(Duration.ofHours(1));
    }

    private static Map<String, Object> authClaimsWith(String name, Object value) {
        Map<String, Object> claims = TestJwtTokens.authClaims();
        if (value == null) {
            claims.remove(name);
        } else {
            claims.put(name, value);
        }
        return claims;
    }

    /* ===== 검증기 주입 (필드 이름으로 빈을 고름) ===== */

    private static AuthenticationVerifyDomainServiceInput input(String token, String source) {
        AuthenticationVerifyDomainServiceInput input = new AuthenticationVerifyDomainServiceInput();
        input.setToken(token);
        input.setSource(source);
        return input;
    }

    /** 같은 토큰이 스프링 컨텍스트의 AuthenticationDomainService에서도 1001로 거절되는지 (HTTP 401이 D4 때문만이 아님을 보임). */
    private void assertDomainRejected1001(String token, String source) {
        assertThatThrownBy(() -> authenticationDomainService.verify(input(token, source)))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1001));
    }

    @Test
    @DisplayName("스프링 컨텍스트의 AuthenticationDomainService가 common·auth·게이트웨이 검증기를 맞게 받음 (각 출처에서 통과, 바꿔 넣으면 거절)")
    void 검증기_주입_확인() {
        AuthenticationVerifyDomainServiceOutput common = authenticationDomainService.verify(
                input(TestJwtTokens.validToken(), Code.TOKEN_SOURCE_COMMON));
        AuthenticationVerifyDomainServiceOutput auth = authenticationDomainService.verify(
                input(TestJwtTokens.validAuthToken(), Code.TOKEN_SOURCE_AUTH));
        AuthenticationVerifyDomainServiceOutput bearerAuth = authenticationDomainService.verify(
                input(TestJwtTokens.validAuthToken(), Code.TOKEN_SOURCE_BEARER));
        AuthenticationVerifyDomainServiceOutput gateway = authenticationDomainService.verify(
                input(TestJwtTokens.validGatewayToken(), Code.TOKEN_SOURCE_GATEWAY));

        assertThat(common.getEmployeeNumber()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThat(auth.getUserId()).isEqualTo(Long.parseLong(TestJwtTokens.AUTH_USER_ID));
        assertThat(auth.getEmployeeNumber()).isNull();
        assertThat(bearerAuth.getUserId()).isEqualTo(Long.parseLong(TestJwtTokens.AUTH_USER_ID));
        assertThat(gateway.getEmployeeNumber()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThatThrownBy(() -> authenticationDomainService.verify(input(TestJwtTokens.validToken(), Code.TOKEN_SOURCE_GATEWAY)))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> authenticationDomainService.verify(input(TestJwtTokens.validToken(), Code.TOKEN_SOURCE_AUTH)))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> authenticationDomainService.verify(input(TestJwtTokens.validAuthToken(), Code.TOKEN_SOURCE_COMMON)))
                .isInstanceOf(DomainException.class);
    }

    /* ===== jwt_token 쿠키 (auth 규칙) ===== */

    @Test
    @DisplayName("검증을 통과하는 auth 토큰도 로그인 아이디 조회(P3-3) 전에는 401·1001이고 하위 호출 0건")
    void 유효한_auth_토큰_로그인_아이디_조회_전_거절() throws Exception {
        assertRejected1001(get(cookie("jwt_token=" + TestJwtTokens.validAuthToken())));
    }

    static Stream<Arguments> authIssuerViolations() {
        return Stream.of(
                Arguments.of("iss 없음", TestJwtTokens.hs256Auth(authClaimsWith("iss", null), TestJwtTokens.AUTH_USER_ID, future())),
                Arguments.of("iss 다름", TestJwtTokens.hs256Auth(authClaimsWith("iss", "other-issuer"), TestJwtTokens.AUTH_USER_ID, future())));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("AUTH-006 jwt_token의 iss가 없거나 기대 발급자와 다르면 401·1001")
    @MethodSource("authIssuerViolations")
    void AUTH_006_iss_규칙_위반_거절(String caseName, String token) throws Exception {
        assertRejected1001(get(cookie("jwt_token=" + token)));
        assertDomainRejected1001(token, Code.TOKEN_SOURCE_AUTH);
    }

    static Stream<Arguments> mixedIssuers() {
        return Stream.of(
                Arguments.of("test_token에 auth 토큰(HS256·iss)", "test_token", TestJwtTokens.validAuthToken(), Code.TOKEN_SOURCE_COMMON),
                Arguments.of("jwt_token에 common 토큰(HS512)", "jwt_token", TestJwtTokens.validToken(), Code.TOKEN_SOURCE_AUTH),
                Arguments.of("jwt_token에 auth 키 바이트로 HS512 서명한 auth 모양 토큰", "jwt_token", TestJwtTokens.sign(
                        TestJwtTokens.AUTH_TEST_SECRET, SignatureAlgorithm.HS512, TestJwtTokens.authClaims(),
                        TestJwtTokens.AUTH_USER_ID, future()), Code.TOKEN_SOURCE_AUTH));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("AUTH-007 쿠키 이름과 맞지 않는 발급처 토큰은 401·1001")
    @MethodSource("mixedIssuers")
    void AUTH_007_발급처_섞인_토큰_거절(String caseName, String cookieName, String token, String source)
            throws Exception {
        assertRejected1001(get(cookie(cookieName + "=" + token)));
        assertDomainRejected1001(token, source);
    }

    static Stream<Arguments> badAuthTokens() {
        return Stream.of(
                Arguments.of("다른 키로 서명", TestJwtTokens.sign(TestJwtTokens.OTHER_SECRET, SignatureAlgorithm.HS256,
                        TestJwtTokens.authClaims(), TestJwtTokens.AUTH_USER_ID, future())),
                Arguments.of("본문 변조(원래 서명 유지)", TestJwtTokens.authTamperedPayload()),
                Arguments.of("alg none", TestJwtTokens.authAlgNone()),
                Arguments.of("만료", TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), TestJwtTokens.AUTH_USER_ID,
                        Instant.now().minusSeconds(1))),
                Arguments.of("sub 숫자 아님", TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), "abc", future())));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("jwt_token의 auth 토큰이 서명·알고리즘·만료·sub 규칙에 어긋나면 401·1001 (대표 경우, 나머지는 단위 테스트)")
    @MethodSource("badAuthTokens")
    void auth_토큰_규칙_위반_거절(String caseName, String token) throws Exception {
        assertRejected1001(get(cookie("jwt_token=" + token)));
        assertDomainRejected1001(token, Code.TOKEN_SOURCE_AUTH);
    }

    /* ===== 자격 증명 출처 (ADR-011, AUTH-010) ===== */

    @Test
    @DisplayName("AUTH-010a 유효한 common Bearer와 유효한 test_token·jwt_token이 함께 오면 Bearer만 보고 통과하고, 하위 요청에 Authorization·두 쿠키가 없음")
    void AUTH_010a_유효한_Bearer와_유효한_두_쿠키_통과() {
        String commonCookie = TestJwtTokens.validToken();
        String authCookie = TestJwtTokens.validAuthToken();

        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())
                .andThen(cookie("test_token=" + commonCookie + "; jwt_token=" + authCookie + "; keep=1"))));

        assertThat(received.headers().get("user_id")).containsExactly(TestJwtTokens.USER_ID);
        assertThat(received.headers().get("employee_number")).containsExactly(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
        assertThat(received.headers().get(HttpHeaders.COOKIE)).containsExactly("keep=1");
        received.headers().forEach((name, values) -> assertThat(String.join("\n", values))
                .as("하위 헤더 %s", name).doesNotContain(commonCookie).doesNotContain(authCookie));
    }

    @Test
    @DisplayName("AUTH-010b Bearer 없이 유효한 test_token·jwt_token이 함께 오면 401·1001, 로그에 토큰 문자열이 없음")
    void AUTH_010b_두_쿠키_거절_로그에_토큰_없음(CapturedOutput output) throws Exception {
        String commonCookie = TestJwtTokens.validToken();
        String authCookie = TestJwtTokens.validAuthToken();

        assertRejected1001(get(cookie("test_token=" + commonCookie + "; jwt_token=" + authCookie)));

        assertThat(output.getAll()).doesNotContain(commonCookie).doesNotContain(authCookie)
                .doesNotContain(TestJwtTokens.TEST_SECRET).doesNotContain(TestJwtTokens.AUTH_TEST_SECRET);
    }

    static Stream<Arguments> badCredentialSources() {
        String validAuth = TestJwtTokens.validAuthToken();
        return Stream.of(
                Arguments.of("이름 모를 쿠키만", cookie("session=abc; other=1")),
                Arguments.of("jwt_token 2개 (한 Cookie 헤더)", cookie("jwt_token=" + validAuth + "; jwt_token=" + validAuth)),
                Arguments.of("jwt_token 2개 (Cookie 헤더 2줄)", cookie("jwt_token=" + validAuth).andThen(cookie("jwt_token=" + validAuth))),
                Arguments.of("빈 jwt_token", cookie("jwt_token=")),
                Arguments.of("Basic + 유효한 jwt_token", (Consumer<HttpHeaders>) headers -> {
                    headers.add(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz");
                    headers.add(HttpHeaders.COOKIE, "jwt_token=" + validAuth);
                }));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("ADR-011 자격 증명 출처 규칙에 어긋나면 401·1001이고 하위 호출 0건")
    @MethodSource("badCredentialSources")
    void 자격_증명_출처_규칙_위반_거절(String caseName, Consumer<HttpHeaders> headers) throws Exception {
        assertRejected1001(get(headers));
    }

    /* ===== Bearer 발급처 판별 (헤더 alg) ===== */

    @Test
    @DisplayName("common 토큰(HS512)을 Bearer로 보내면 지금처럼 통과함 (회귀)")
    void common_Bearer_통과() {
        ReceivedRequest received = assertForwarded(get(bearer(TestJwtTokens.validToken())));

        assertThat(received.headers().get("user_id")).containsExactly(TestJwtTokens.USER_ID);
        assertThat(received.headers().get("employee_number")).containsExactly(TestJwtTokens.EMPLOYEE_NUMBER);
    }

    @Test
    @DisplayName("auth 토큰(HS256)을 Bearer로 보내면 auth 경로로 검증되지만 로그인 아이디 조회(P3-3) 전이라 401·1001")
    void auth_Bearer_로그인_아이디_조회_전_거절() throws Exception {
        assertRejected1001(get(bearer(TestJwtTokens.validAuthToken())));
    }

    static Stream<Arguments> badBearerHeaders() {
        String valid = TestJwtTokens.validToken();
        return Stream.of(
                Arguments.of("alg HS384", TestJwtTokens.replaceHeaderSegment(valid,
                        TestJwtTokens.base64UrlJson("{\"alg\":\"HS384\",\"kid\":\"my-app-key\"}"))),
                Arguments.of("alg none", TestJwtTokens.algNone()),
                Arguments.of("RS256", TestJwtTokens.rs256()),
                Arguments.of("헤더 Base64URL 아님", TestJwtTokens.replaceHeaderSegment(valid, "!!!")),
                Arguments.of("헤더 JSON 아님", TestJwtTokens.replaceHeaderSegment(valid, TestJwtTokens.base64UrlJson("not-json"))),
                Arguments.of("헤더에 alg 없음", TestJwtTokens.replaceHeaderSegment(valid,
                        TestJwtTokens.base64UrlJson("{\"kid\":\"my-app-key\"}"))),
                Arguments.of("점 없음", "abcdef"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("Bearer 토큰 헤더의 alg가 HS512·HS256이 아니거나 헤더를 읽을 수 없으면 401·1001")
    @MethodSource("badBearerHeaders")
    void Bearer_헤더_alg_판별_실패_거절(String caseName, String token) throws Exception {
        assertRejected1001(get(bearer(token)));
    }
}
