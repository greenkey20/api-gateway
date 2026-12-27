package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.server.ServerWebExchange;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.TestJwtTokens;
import com.tradegene.api_gateway.support.TestSessionCookies;
import com.tradegene.api_gateway.web.RequestAttributes;

import reactor.core.publisher.Mono;

/**
 * 관리 API 인증 (gateway.admin.enabled=true): /api/** 가운데 로그인을 뺀 모든 경로에 common Bearer 토큰이 있어야 하고,
 * 통과하면 토큰의 로그인 아이디가 Reactor Context로 전해짐. 경로를 다르게 적어도 피할 수 없음.
 * 요청 경로와 헤더를 적은 그대로 보내려고 JDK HttpClient를 씀.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"gateway.admin.enabled=true", "gateway.login.enabled=true"})
@ExtendWith(OutputCaptureExtension.class)
class AdminAuthenticationTest {

    private static final String PATH = "/api/test-admin/register";

    @LocalServerPort
    private int port;

    @Autowired
    private AdminTestController controller;

    @Autowired
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 관리 API 자리에 둔 테스트용 컨트롤러. Context의 로그인 아이디를 돌려줌 */
    @RestController
    static class AdminTestController {

        private volatile int called;

        @PostMapping(PATH)
        Mono<String> register(ServerWebExchange exchange) {
            called++;
            return Mono.deferContextual(context -> Mono.just(context.get(RequestAttributes.EMPLOYEE_NUMBER)
                    + " " + exchange.getAttribute(RequestAttributes.USER_ID)));
        }
    }

    @TestConfiguration
    static class Config {

        @Bean
        AdminTestController adminTestController() {
            return new AdminTestController();
        }
    }

    @BeforeEach
    void clear() {
        controller.called = 0;
    }

    private HttpResponse<String> send(String method, String path, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20))
                .method(method, HttpRequest.BodyPublishers.noBody());
        for (int i = 0; i < headers.length; i += 2) {
            request.header(headers[i], headers[i + 1]);
        }
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private JsonNode assertRejected(HttpResponse<String> response, int status, String errorCode) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        JsonNode content = objectMapper.readTree(response.body()).path("content");
        assertThat(content.path("errorCode").asText()).isEqualTo(errorCode);
        // 거절 사유는 접근 로그에만 남김
        assertThat(content.path("extraMessage").asText()).isEqualTo(content.path("errorMessage").asText());
        assertThat(controller.called).isZero();
        return content;
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    /* ===== 통과 ===== */

    @Test
    @DisplayName("유효한 common Bearer 토큰은 통과하고, 신원은 헤더가 아니라 토큰에서 꺼냄. 쿠키가 함께 있어도 Bearer만 봄")
    void common_토큰_통과() throws Exception {
        HttpResponse<String> response = send("POST", PATH, "Authorization", bearer(TestJwtTokens.validToken()),
                "employee_number", "E99999", "user_id", "99999", "Cookie", TestSessionCookies.cookie(TestSessionCookies.validToken()));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER + " " + TestJwtTokens.USER_ID);
    }

    /* ===== 거절 ===== */

    static Stream<Arguments> rejectedRequests() {
        String[] duplicated = {"Authorization", bearer(TestJwtTokens.validToken()), "Authorization", bearer(TestJwtTokens.validToken())};
        return Stream.of(
                rejected("토큰도 쿠키도 없음", 401, "1001", "TOKEN_MISSING"),
                rejected("이름 모를 쿠키만", 401, "1001", "TOKEN_MISSING", "Cookie", "theme=dark"),
                rejected("Bearer가 아님", 401, "1001", "AUTHORIZATION_INVALID", "Authorization", "Basic dGVzdA=="),
                rejected("Bearer 뒤가 빔", 401, "1001", "AUTHORIZATION_INVALID", "Authorization", "Bearer "),
                rejected("소문자 bearer", 401, "1001", "AUTHORIZATION_INVALID", "Authorization", "bearer " + TestJwtTokens.validToken()),
                rejected("Authorization 두 개", 401, "1001", "CREDENTIAL_DUPLICATED", duplicated),
                rejected("서명이 틀림", 401, "1001", "SIGNATURE_INVALID", "Authorization", bearer(TestJwtTokens.signedWithOtherKey())),
                rejected("만료", 401, "1001", "TOKEN_EXPIRED", "Authorization", bearer(TestJwtTokens.hs512(TestJwtTokens.commonClaims(),
                        TestJwtTokens.EMPLOYEE_NUMBER, Instant.now().minusSeconds(1)))),
                rejected("서명 없음", 401, "1001", "ALGORITHM_NOT_ALLOWED", "Authorization", bearer(TestJwtTokens.algNone())),
                rejected("로그인 아이디 없는 common 토큰", 401, "1001", "CLAIM_INVALID", "Authorization", bearer(TestJwtTokens.hs512(
                        TestJwtTokens.commonClaims(), null, Instant.now().plusSeconds(3600)))),
                rejected("Bearer가 틀리면 쿠키로 넘어가지 않음", 401, "1001", "SIGNATURE_INVALID",
                        "Authorization", bearer(TestJwtTokens.signedWithOtherKey()), "Cookie", "test_token=" + TestJwtTokens.validToken()),
                rejected("유효한 auth 토큰", 403, "1002", "ISSUER_INVALID", "Authorization", bearer(TestJwtTokens.validAuthToken())),
                rejected("유효한 게이트웨이 토큰", 403, "1002", "ISSUER_INVALID", "Authorization", bearer(TestJwtTokens.validGatewayToken())),
                rejected("common 쿠키만", 403, "1002", "TOKEN_MISSING", "Cookie", "test_token=" + TestJwtTokens.validToken()),
                rejected("auth 쿠키만", 403, "1002", "TOKEN_MISSING", "Cookie", "jwt_token=" + TestJwtTokens.validAuthToken()),
                rejected("웹 세션 쿠키만", 403, "1002", "TOKEN_MISSING",
                        "Cookie", TestSessionCookies.cookie(TestSessionCookies.validToken())),
                rejected("나뉜 웹 세션 쿠키만", 403, "1002", "TOKEN_MISSING",
                        "Cookie", TestSessionCookies.chunked(TestSessionCookies.SECURE_NAME, TestSessionCookies.validToken(), 2)));
    }

    private static Arguments rejected(String name, int status, String errorCode, String reason, String... headers) {
        return Arguments.of(name, status, errorCode, reason, headers);
    }

    @ParameterizedTest(name = "{0} → {1}·{2}")
    @DisplayName("common Bearer 토큰이 아니면 거절하고 컨트롤러에 닿지 않음. 사유는 접근 로그에 남음")
    @MethodSource("rejectedRequests")
    void 거절(String name, int status, String errorCode, String reason, String[] headers, CapturedOutput output) throws Exception {
        assertRejected(send("POST", PATH, headers), status, errorCode);

        assertThat(output.getAll().lines().filter(line -> line.contains("access method=POST uri=" + PATH)))
                .isNotEmpty().allMatch(line -> line.contains("reason=" + reason));
    }

    /* ===== 경로 ===== */

    @ParameterizedTest(name = "{0}")
    @DisplayName("컨트롤러가 같은 경로로 보는 글자는 모두 막음: 퍼센트 인코딩, 세미콜론 뒤의 값")
    @ValueSource(strings = {"/%61pi/test-admin/register", "/api;x=1/test-admin/register", "/api/test-admin;a=b/%72egister"})
    void 다르게_적은_경로(String path) throws Exception {
        assertRejected(send("POST", path), 401, "1001");

        // 실제로 컨트롤러에 닿는 경로임
        assertThat(send("POST", path, "Authorization", bearer(TestJwtTokens.validToken())).statusCode()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("컨트롤러가 다른 경로로 보는 글자는 토큰이 있어도 컨트롤러에 닿지 않음")
    @ValueSource(strings = {"//api/test-admin/register", "/API/test-admin/register", "/api//test-admin/register",
            "/x/../api/test-admin/register", "/api%2Ftest-admin/register"})
    void 컨트롤러에_닿지_않는_경로(String path) throws Exception {
        assertThat(send("POST", path).statusCode()).isIn(401, 404);
        assertThat(send("POST", path, "Authorization", bearer(TestJwtTokens.validToken())).statusCode()).isEqualTo(404);
        assertThat(controller.called).isZero();
    }

    @Test
    @DisplayName("로그인을 뺀 모든 /api 매핑과 없는 /api 경로는 토큰이 없으면 401")
    void 모든_매핑에_걸림() throws Exception {
        List<String> paths = requestMappingHandlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternsCondition().getPatterns().stream())
                .map(pattern -> pattern.getPatternString())
                .filter(pattern -> pattern.startsWith("/api")).toList();
        assertThat(paths).contains(PATH, "/api/user/login", "/api/api/register", "/api/api/modify", "/api/api/cancel",
                "/api/api/scroll");

        for (String path : Stream.concat(paths.stream(), Stream.of("/api", "/api/none", "/api/user/login/x", "/api/user/login/")).toList()) {
            for (String method : List.of("GET", "POST", "PUT", "DELETE")) {
                if (!path.equals("/api/user/login")) {
                    assertRejected(send(method, path), 401, "1001");
                }
            }
        }
    }

    @Test
    @DisplayName("로그인 API와 지표는 토큰 없이 부를 수 있음")
    void 막지_않는_경로() throws Exception {
        HttpResponse<String> login = send("POST", "/api/user/login");
        // 본문이 없어 입력 오류까지 감
        assertThat(login.statusCode()).isEqualTo(400);
        assertThat(objectMapper.readTree(login.body()).path("content").path("errorCode").asText()).isEqualTo("0003");
        assertThat(send("GET", "/metrics/health/liveness").statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("CORS를 먼저 봄: 허용한 화면의 사전 요청은 토큰 없이 200, 허용하지 않은 화면은 토큰이 있어도 403")
    void CORS가_먼저임() throws Exception {
        HttpResponse<String> preflight = send("OPTIONS", PATH, "Origin", "http://screen.example", "Access-Control-Request-Method", "POST");
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).hasValue("http://screen.example");

        // 거절 응답에도 CORS 헤더가 있어야 화면이 오류를 읽을 수 있음
        HttpResponse<String> rejected = send("POST", PATH, "Origin", "http://screen.example");
        assertThat(rejected.statusCode()).isEqualTo(401);
        assertThat(rejected.headers().firstValue("Access-Control-Allow-Origin")).hasValue("http://screen.example");

        assertThat(send("POST", PATH, "Origin", "http://other.example", "Authorization", bearer(TestJwtTokens.validToken())).statusCode())
                .isEqualTo(403);
        assertThat(controller.called).isZero();
    }
}
