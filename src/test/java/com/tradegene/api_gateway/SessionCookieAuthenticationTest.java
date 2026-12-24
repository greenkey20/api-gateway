package com.tradegene.api_gateway;

import static com.tradegene.api_gateway.support.TestSessionCookies.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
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
import com.tradegene.api_gateway.support.TestSessionCookies;

/**
 * 웹 세션 쿠키 인증 테스트 (ADR-035): 어느 증명서를 보는지, 쿠키를 읽는 규칙, 하위 서비스가 받는 헤더와 쿠키,
 * 세션 쿠키로 온 POST의 Origin 확인을 실제 HTTP로 확인함. 판정은 목 서버가 실제로 받은 요청으로 함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionCookieAuthenticationTest {

    private static final String PATH = "/mock/items";

    private static final String ORIGIN = "http://screen.example";

    private static MockDownstreamServer mockDownstream;

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void mockRoute(DynamicPropertyRegistry registry) {
        mockDownstream = MockDownstreamServer.start()
                .stub(PATH, Stub.status(200).body("ok".getBytes(StandardCharsets.UTF_8)));
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "session-test-mock");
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
        // 기동 직후 첫 요청은 느린 PC에서 기본 제한 5초를 넘을 수 있음
        webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(20)).build();
        mockDownstream.clearReceived();
    }

    private EntityExchangeResult<byte[]> send(HttpMethod method, Consumer<HttpHeaders> headers) {
        return webTestClient.method(method).uri(PATH).headers(headers).exchange().expectBody().returnResult();
    }

    private static Consumer<HttpHeaders> cookie(String cookieHeader) {
        return headers -> headers.add(HttpHeaders.COOKIE, cookieHeader);
    }

    private ReceivedRequest assertForwarded(EntityExchangeResult<byte[]> result, String userId, String employeeNumber) {
        assertThat(result.getStatus().value()).isEqualTo(200);
        assertThat(mockDownstream.receivedCount()).isEqualTo(1);
        ReceivedRequest received = mockDownstream.receivedRequests().get(0);
        assertThat(received.headers().get("user_id")).containsExactly(userId);
        assertThat(received.headers().get("employee_number")).containsExactly(employeeNumber);
        assertThat(String.valueOf(received.headers().get(HttpHeaders.COOKIE)))
                .doesNotContain("session-token=", "session-token.", "test_token", "jwt_token");
        assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
        return received;
    }

    private void assertRejected(EntityExchangeResult<byte[]> result, int status, String errorCode) throws Exception {
        assertThat(result.getStatus().value()).isEqualTo(status);
        JsonNode root = objectMapper.readTree(result.getResponseBodyContent());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo(errorCode);
        assertThat(mockDownstream.receivedCount()).isZero();
    }

    /* ===== 통과 ===== */

    static Stream<Arguments> validCookies() {
        String token = validToken();
        String[] chunks = chunks(NAME, token, 3);
        return Stream.of(
                Arguments.of("http 이름", cookie(cookieOf(token))),
                Arguments.of("https 이름", cookie(SECURE_NAME + "=" + token)),
                Arguments.of("조각 1개", cookie(chunked(NAME, token, 1))),
                Arguments.of("조각 3개", cookie(chunked(NAME, token, 3))),
                Arguments.of("조각 3개, 순서가 섞임", cookie(chunks[2] + "; " + chunks[0] + "; " + chunks[1])),
                Arguments.of("https 이름, 조각 5개", cookie(chunked(SECURE_NAME, token, 5))),
                Arguments.of("발급 뒤 10시간이 막 지남 (15초 안)", cookie(TestSessionCookies.cookie(encrypt(issued(sessionSeconds() + 5))))));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("정상 세션 쿠키는 통과하고 신원 헤더는 세션 값, 세션 쿠키는 하위로 가지 않음")
    @MethodSource("validCookies")
    void 정상_통과(String name, Consumer<HttpHeaders> headers) {
        assertForwarded(send(HttpMethod.GET, headers), String.valueOf(USER_ID), EMPLOYEE_NUMBER);
    }

    @Test
    @DisplayName("위조한 신원 헤더는 세션 값으로 바뀌고, entity_id·portfolio_id와 다른 쿠키는 그대로 전달됨")
    void 신원_헤더_교체() {
        ReceivedRequest received = assertForwarded(send(HttpMethod.GET, headers -> {
            headers.add(HttpHeaders.COOKIE, "theme=dark; " + cookieOf(validToken()) + "; next-auth.session-token2=x");
            headers.add("user_id", "999");
            headers.add("USER_ID", "998");
            headers.add("employee_number", "FAKE");
            headers.add("entity_id", "11");
            headers.add("portfolio_id", "21");
        }), String.valueOf(USER_ID), EMPLOYEE_NUMBER);

        assertThat(received.headers().get("entity_id")).containsExactly("11");
        assertThat(received.headers().get("portfolio_id")).containsExactly("21");
        // 점 없이 이어지는 이름은 세션 쿠키가 아님
        assertThat(received.headers().getFirst(HttpHeaders.COOKIE)).contains("theme=dark", "next-auth.session-token2=x");
    }

    private static String cookieOf(String token) {
        return TestSessionCookies.cookie(token);
    }

    @Test
    @DisplayName("조각 2개가 꽉 찬 쿠키(8KB 초과)도 통과함")
    void 큰_쿠키_통과() {
        String token = encrypt(claimsWith("user_all_detail", "x".repeat(5_500)));
        String header = chunked(NAME, token, 2);
        assertThat(header.length()).isBetween(7_500, 8_100);

        assertForwarded(send(HttpMethod.GET, headers -> {
            headers.add(HttpHeaders.COOKIE, header);
            headers.add("Referer", "http://screen.example/" + "a".repeat(700));
        }), String.valueOf(USER_ID), EMPLOYEE_NUMBER);
    }

    /* ===== 거절: 쿠키 ===== */

    static Stream<Arguments> invalidCookies() {
        String token = validToken();
        String[] chunks = chunks(NAME, token, 3);
        return Stream.of(
                Arguments.of("다른 키", cookie(cookieOf(encryptWithOtherKey()))),
                Arguments.of("변조: 헤더", cookie(cookieOf(tampered(0)))),
                Arguments.of("변조: IV", cookie(cookieOf(tampered(2)))),
                Arguments.of("변조: 암호문", cookie(cookieOf(tampered(3)))),
                Arguments.of("변조: 인증 태그", cookie(cookieOf(tampered(4)))),
                Arguments.of("exp 만료", cookie(cookieOf(encrypt(claimsWith("exp", claims().get("iat") instanceof Long iat ? iat - 60 : 0L))))),
                Arguments.of("발급 뒤 10시간 지남, exp는 남음", cookie(cookieOf(encrypt(issued(sessionSeconds() + 30))))),
                Arguments.of("빈 값", cookie(NAME + "=")),
                Arguments.of("토큰 모양이 아님", cookie(cookieOf("not-a-token"))),
                Arguments.of("처음 조각 없음", cookie(chunks[1] + "; " + chunks[2])),
                Arguments.of("중간 조각 없음", cookie(chunks[0] + "; " + chunks[2])),
                Arguments.of("마지막 조각 없음", cookie(chunks[0] + "; " + chunks[1])),
                Arguments.of("조각 6개 (상한 5개)", cookie(chunked(NAME, token, 6))),
                Arguments.of("번호가 숫자가 아님", cookie(cookieOf(token) + "; " + NAME + ".x=a")),
                Arguments.of("번호 앞에 0", cookie(NAME + ".00=" + token)),
                Arguments.of("같은 이름 두 개", cookie(cookieOf(token) + "; " + cookieOf(token))),
                Arguments.of("같은 조각 두 개", cookie(chunked(NAME, token, 2) + "; " + chunks(NAME, token, 2)[1])),
                Arguments.of("조각과 온전한 쿠키가 함께", cookie(chunked(NAME, token, 3) + "; " + cookieOf(token))),
                Arguments.of("http, https 이름이 함께", cookie(cookieOf(token) + "; " + SECURE_NAME + "=" + token)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("잘못된 세션 쿠키는 401·1001, 하위 호출 0건")
    @MethodSource("invalidCookies")
    void 잘못된_쿠키_거절(String name, Consumer<HttpHeaders> headers) throws Exception {
        assertRejected(send(HttpMethod.GET, headers), 401, "1001");
    }

    @Test
    @DisplayName("쿠키 값에 쓸 수 없는 글자가 있으면 읽히지 않아 없는 것과 같음: 혼자면 401, test_token이 있으면 그 사용자. 하위로 가지 않음")
    void 읽히지_않는_쿠키() throws Exception {
        String broken = NAME + "=a,b";
        assertRejected(send(HttpMethod.GET, cookie(broken)), 401, "1001");
        assertForwarded(send(HttpMethod.GET, cookie(broken + "; test_token=" + TestJwtTokens.validToken())),
                TestJwtTokens.USER_ID, TestJwtTokens.EMPLOYEE_NUMBER);
    }

    /* ===== 어느 증명서를 보는지 (ADR-035 4-1절) ===== */

    @Test
    @DisplayName("Bearer가 정상이면 세션 쿠키가 정상이든 틀리든 Bearer의 사용자이고, 세션 쿠키는 하위로 가지 않음")
    void Bearer_우선() {
        for (String session : new String[] {cookieOf(validToken()), cookieOf("broken"), NAME + ".x=a"}) {
            mockDownstream.clearReceived();
            assertForwarded(send(HttpMethod.GET, headers -> {
                headers.setBearerAuth(TestJwtTokens.validToken());
                headers.add(HttpHeaders.COOKIE, session);
            }), TestJwtTokens.USER_ID, TestJwtTokens.EMPLOYEE_NUMBER);
        }
    }

    @Test
    @DisplayName("Bearer가 틀리면 세션 쿠키가 정상이어도 401·1001")
    void Bearer_틀리면_거절() throws Exception {
        assertRejected(send(HttpMethod.GET, headers -> {
            headers.setBearerAuth(TestJwtTokens.tamperedSignature());
            headers.add(HttpHeaders.COOKIE, cookieOf(validToken()));
        }), 401, "1001");
    }

    static Stream<String> otherTokenCookies() {
        return Stream.of(
                "jwt_token=" + TestJwtTokens.validAuthToken(),
                "jwt_token=expired-or-broken",
                "test_token=" + TestJwtTokens.validToken(),
                "test_token=" + TestJwtTokens.validToken() + "; jwt_token=" + TestJwtTokens.validAuthToken());
    }

    @ParameterizedTest
    @DisplayName("세션 쿠키가 정상이면 test_token·jwt_token은 보지 않고 세션의 사용자, 틀리면 다른 토큰이 정상이어도 401")
    @MethodSource("otherTokenCookies")
    void 세션_쿠키가_먼저(String others) throws Exception {
        assertForwarded(send(HttpMethod.GET, cookie(others + "; " + cookieOf(validToken()))),
                String.valueOf(USER_ID), EMPLOYEE_NUMBER);

        mockDownstream.clearReceived();
        assertRejected(send(HttpMethod.GET, cookie(others + "; " + cookieOf(tampered(3)))), 401, "1001");
    }

    /* ===== 화면 주소 (Origin) ===== */

    @Test
    @DisplayName("세션 쿠키로 온 POST: 허용한 Origin은 통과, Origin이 없거나 비면 403, 허용하지 않은 Origin은 403")
    void POST_Origin_확인() throws Exception {
        Consumer<HttpHeaders> session = cookie(cookieOf(validToken()));

        assertForwarded(send(HttpMethod.POST, session.andThen(headers -> headers.setOrigin(ORIGIN))),
                String.valueOf(USER_ID), EMPLOYEE_NUMBER);
        mockDownstream.clearReceived();

        assertRejected(send(HttpMethod.POST, session), 403, "1002");
        for (String origin : new String[] {"http://evil.example", "null", ""}) {
            assertThat(send(HttpMethod.POST, session.andThen(headers -> headers.set(HttpHeaders.ORIGIN, origin)))
                    .getStatus().value()).as("Origin '%s'", origin).isEqualTo(403);
        }
        assertThat(mockDownstream.receivedCount()).isZero();
    }

    @Test
    @DisplayName("만료·변조된 세션으로 온 POST: Origin이 없으면 403(Origin을 먼저 봄), 허용한 Origin이면 401")
    void 틀린_세션의_POST는_Origin_먼저() throws Exception {
        for (String token : new String[] {encrypt(issued(sessionSeconds() + 30)), tampered(3)}) {
            Consumer<HttpHeaders> session = cookie(cookieOf(token));
            assertRejected(send(HttpMethod.POST, session), 403, "1002");
            assertRejected(send(HttpMethod.POST, session.andThen(headers -> headers.setOrigin(ORIGIN))), 401, "1001");
        }
    }

    @Test
    @DisplayName("Bearer로 온 POST는 Origin이 없어도 통과함 (SDK)")
    void SDK_POST_통과() {
        assertForwarded(send(HttpMethod.POST, headers -> headers.setBearerAuth(TestJwtTokens.validGatewayToken())),
                TestJwtTokens.USER_ID, TestJwtTokens.EMPLOYEE_NUMBER);
    }
}
