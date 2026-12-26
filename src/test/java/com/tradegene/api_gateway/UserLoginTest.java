package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.RawDownstreamServer;
import com.tradegene.api_gateway.support.RawDownstreamServer.ReceivedRequest;
import com.tradegene.api_gateway.support.RawDownstreamServer.Script;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * SDK 로그인 API(POST /api/user/login) 테스트: common(가짜 서버) 응답마다 정한 상태·오류 코드로 답하는지, common을 1번만 부르는지,
 * 성공 응답에 게이트웨이 토큰만 있는지, 로그에 비밀번호와 토큰이 남지 않는지 확인함.
 * common 시간 제한은 기본 설정(5초)을 그대로 씀. 로그 확인을 위해 웹·HTTP 클라이언트 로그를 DEBUG로 켬.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gateway.login.enabled=true",
        "logging.level.org.springframework.web=DEBUG",
        "logging.level.org.springframework.http=DEBUG",
        "logging.level.reactor.netty.http=DEBUG",
        "logging.level.com.tradegene=DEBUG"})
@ExtendWith(OutputCaptureExtension.class)
class UserLoginTest {

    private static final String PASSWORD = "test-only-password-value";

    private static final String SUCCESS_BODY =
            "{\"status\":\"success\",\"content\":{\"id\":999,\"user_defined_field\":\"E12345\",\"user_name\":\"테스트\"}}";

    // common의 오류 문구 (게이트웨이 응답에 나오면 안 됨)
    private static final String COMMON_MESSAGE = "common-internal-message";

    private static final Duration COMMON_TIMEOUT = Duration.ofSeconds(5);

    private static RawDownstreamServer common;

    @LocalServerPort
    private int port;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void commonUrl(DynamicPropertyRegistry registry) {
        common = RawDownstreamServer.start(RawDownstreamServer.SILENT);
        registry.add("gateway.common.url", common::baseUrl);
    }

    @AfterAll
    static void stopCommon() {
        common.stop();
    }

    @BeforeEach
    void clear() {
        common.clear();
    }

    /* ===== 보조 ===== */

    /** 클라이언트 로그가 같은 출력에 섞이지 않게 JDK HttpClient를 씀 (WebTestClient는 DEBUG에서 요청 본문을 남김) */
    private HttpResponse<String> login(String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/user/login"))
                .timeout(Duration.ofSeconds(20))
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> login(Map<String, String> body) throws Exception {
        return login(objectMapper.writeValueAsString(body));
    }

    private HttpResponse<String> login() throws Exception {
        return login(Map.of("user_defined_field", TestJwtTokens.EMPLOYEE_NUMBER, "password", PASSWORD));
    }

    private static Script reply(int status, String body, String... cookies) {
        List<String> headers = Stream.of(cookies).map(cookie -> "Set-Cookie: " + cookie).toList();
        return socket -> RawDownstreamServer.respond(socket, status, "application/json", headers, body);
    }

    private static String tokenCookie(String token) {
        return "test_token=" + token + "; Path=/; Max-Age=86400; Secure; HttpOnly; SameSite=None";
    }

    private static String error(String code) {
        return "{\"status\":\"error\",\"content\":{\"errorCode\":\"" + code + "\",\"errorMessage\":\"" + COMMON_MESSAGE
                + "\",\"extraMessage\":\"" + COMMON_MESSAGE + "\"}}";
    }

    private JsonNode assertError(HttpResponse<String> result, int status, String errorCode, int commonCalls)
            throws Exception {
        String body = result.body();
        assertThat(result.statusCode()).as("응답 본문 %s", body).isEqualTo(status);
        assertThat(body).doesNotContain(COMMON_MESSAGE).doesNotContain("127.0.0.1").doesNotContain(PASSWORD);
        JsonNode content = objectMapper.readTree(body).path("content");
        assertThat(content.path("errorCode").asText()).isEqualTo(errorCode);
        assertThat(common.receivedCount()).isEqualTo(commonCalls);
        return content;
    }

    /* ===== 성공 ===== */

    @Test
    @DisplayName("로그인 성공: 200·no-store·응답 칸은 access_token·token_type·expires_in·user_id 4개이고 common 토큰은 없음. common에는 로그인 아이디, 비밀번호, ldap_login_yn=N, 접속 IP를 1번 보냄")
    void 로그인_성공() throws Exception {
        String commonToken = TestJwtTokens.validToken();
        common.script(reply(200, SUCCESS_BODY, "other=1; Path=/", tokenCookie(commonToken)));

        HttpResponse<String> result = login();

        String body = result.body();
        assertThat(result.statusCode()).as("응답 본문 %s", body).isEqualTo(200);
        assertThat(result.headers().allValues(HttpHeaders.CACHE_CONTROL)).containsExactly("no-store");
        assertThat(result.headers().allValues(HttpHeaders.SET_COOKIE)).isEmpty();
        JsonNode root = objectMapper.readTree(body);
        assertThat(root.path("status").asText()).isEqualTo("success");
        JsonNode content = root.path("content");
        assertThat(content.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("access_token", "token_type", "expires_in", "user_id");
        assertThat(content.path("access_token").asText().split("\\.")).hasSize(3);
        assertThat(content.path("token_type").asText()).isEqualTo("Bearer");
        // 10시간(초), 사용자 ID는 응답 본문의 id가 아니라 common 토큰의 userId. 둘 다 JSON 숫자
        assertThat(content.path("expires_in").isIntegralNumber()).isTrue();
        assertThat(content.path("expires_in").asLong()).isEqualTo(36000L);
        assertThat(content.path("user_id").isIntegralNumber()).isTrue();
        assertThat(content.path("user_id").asLong()).isEqualTo(Long.parseLong(TestJwtTokens.USER_ID));
        assertThat(body).doesNotContain(commonToken);

        assertThat(common.receivedCount()).isEqualTo(1);
        ReceivedRequest received = common.receivedRequests().get(0);
        assertThat(received.requestLine()).isEqualTo("POST /api/user/login HTTP/1.1");
        assertThat(objectMapper.readTree(received.body())).isEqualTo(objectMapper.valueToTree(Map.of(
                "user_defined_field", TestJwtTokens.EMPLOYEE_NUMBER, "password", PASSWORD, "ldap_login_yn", "N")));
        assertThat(received.headers().get("HTTP_CLIENT_IP")).containsExactly("127.0.0.1");
        assertThat(received.headers()).doesNotContainKey("X-Forwarded-For");
        assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
    }

    /* ===== 입력 오류 ===== */

    static Stream<Arguments> missingInputs() {
        return Stream.of(
                Arguments.of("로그인 아이디 없음", Map.of("password", PASSWORD), "아이디"),
                Arguments.of("로그인 아이디 공백", Map.of("user_defined_field", "  ", "password", PASSWORD), "아이디"),
                Arguments.of("비밀번호 없음", Map.of("user_defined_field", "E1"), "비밀번호"),
                Arguments.of("비밀번호 빈 값", Map.of("user_defined_field", "E1", "password", ""), "비밀번호"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("로그인 아이디나 비밀번호가 없으면 400·0001, common 호출 0건")
    @MethodSource("missingInputs")
    void 필수값_누락_0001(String name, Map<String, String> body, String field) throws Exception {
        assertThat(assertError(login(body), 400, "0001", 0).path("extraMessage").asText()).endsWith(field);
    }

    @Test
    @DisplayName("JSON이 아닌 본문은 400·1009, common 호출 0건, 응답·로그에 본문 내용 없음")
    void 깨진_본문_1009(CapturedOutput output) throws Exception {
        assertError(login("{\"password\":\"" + PASSWORD), 400, "1009", 0);

        assertThat(output.getAll()).doesNotContain(PASSWORD);
    }

    /* ===== common 응답별 ===== */

    static Stream<Arguments> commonFailures() {
        String valid = TestJwtTokens.validToken();
        Instant future = Instant.now().plus(Duration.ofHours(1));
        return Stream.of(
                Arguments.of("400·0002 (비밀번호 오류 등)", reply(400, error("0002")), 401, "1001"),
                Arguments.of("400·0001", reply(400, error("0001")), 503, "1005"),
                Arguments.of("400·본문 코드 없음", reply(400, "{}"), 503, "1005"),
                Arguments.of("401·0002 (상태가 다름)", reply(401, error("0002")), 503, "1005"),
                Arguments.of("404", reply(404, error("9999")), 503, "1005"),
                Arguments.of("500·0002 (상태가 다름)", reply(500, error("0002")), 503, "1005"),
                Arguments.of("500·9999", reply(500, error("9999")), 503, "1005"),
                Arguments.of("503", reply(503, error("1005")), 503, "1005"),
                Arguments.of("302", reply(302, "{}", tokenCookie(valid)), 503, "1005"),
                Arguments.of("200인데 status=error", reply(200, error("0002"), tokenCookie(valid)), 503, "1005"),
                Arguments.of("200인데 JSON 아님", reply(200, "not-json", tokenCookie(valid)), 503, "1005"),
                Arguments.of("200인데 본문 없음", reply(200, "", tokenCookie(valid)), 503, "1005"),
                Arguments.of("200인데 HTML", (Script) socket -> RawDownstreamServer.respond(socket, 200, "text/html",
                        List.of("Set-Cookie: " + tokenCookie(valid)), "<html></html>"), 503, "1005"),
                Arguments.of("토큰 쿠키 없음", reply(200, SUCCESS_BODY, "other=1"), 503, "1005"),
                Arguments.of("이름이 비슷한 쿠키만", reply(200, SUCCESS_BODY, "Test_Token=" + valid, "x_test_token=" + valid), 503, "1005"),
                Arguments.of("토큰 쿠키 빈 값", reply(200, SUCCESS_BODY, tokenCookie("")), 503, "1005"),
                Arguments.of("토큰 쿠키 2개 (같은 값)", reply(200, SUCCESS_BODY, tokenCookie(valid), tokenCookie(valid)), 503, "1005"),
                Arguments.of("토큰 쿠키 2개 (다른 값)", reply(200, SUCCESS_BODY, tokenCookie(valid), tokenCookie("x")), 503, "1005"),
                Arguments.of("토큰 서명 오류", reply(200, SUCCESS_BODY, tokenCookie(TestJwtTokens.signedWithOtherKey())), 503, "1005"),
                Arguments.of("토큰 만료", reply(200, SUCCESS_BODY, tokenCookie(TestJwtTokens.hs512(TestJwtTokens.commonClaims(),
                        TestJwtTokens.EMPLOYEE_NUMBER, Instant.now().minusSeconds(1)))), 503, "1005"),
                Arguments.of("토큰에 로그인 아이디 없음", reply(200, SUCCESS_BODY,
                        tokenCookie(TestJwtTokens.hs512(TestJwtTokens.commonClaims(), null, future))), 503, "1005"),
                Arguments.of("common 토큰 자리에 게이트웨이 토큰", reply(200, SUCCESS_BODY,
                        tokenCookie(TestJwtTokens.validGatewayToken())), 503, "1005"),
                Arguments.of("받은 뒤 정상 종료", RawDownstreamServer.CLOSE, 503, "1005"),
                Arguments.of("받은 뒤 강제 종료", RawDownstreamServer.RESET, 503, "1005"));
    }

    @ParameterizedTest(name = "{0} → {2}·{3}")
    @DisplayName("common 응답이 성공이 아니면 정한 상태·코드로 답하고 common 문구는 넣지 않음, common 호출 1건")
    @MethodSource("commonFailures")
    void common_실패_응답(String name, Script script, int status, String errorCode) throws Exception {
        common.script(script);

        JsonNode content = assertError(login(), status, errorCode, 1);

        assertThat(content.path("extraMessage").asText()).isEqualTo(content.path("errorMessage").asText());
    }

    /* ===== 시간 제한 ===== */

    static Stream<Arguments> slowCommons() {
        return Stream.of(
                Arguments.of("응답 없음", RawDownstreamServer.SILENT),
                // 본문을 0.3초마다 한 글자씩 9초 동안 보냄 → 조각 사이 간격은 짧지만 전체는 5초를 넘음
                Arguments.of("본문이 조금씩 옴", (Script) socket -> {
                    RawDownstreamServer.write(socket, "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 30\r\n"
                            + "Set-Cookie: " + tokenCookie(TestJwtTokens.validToken()) + "\r\n\r\n");
                    for (int i = 0; i < 30; i++) {
                        RawDownstreamServer.write(socket, " ");
                        Thread.sleep(300);
                    }
                }));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("common 응답이 끝까지 오는 데 5초가 넘으면 5초에 504·1006이고 common 연결은 끊김, 호출 1건")
    @MethodSource("slowCommons")
    void common_시간_초과_1006(String name, Script script) throws Exception {
        common.script(script);

        long started = System.nanoTime();
        HttpResponse<String> result = login();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertError(result, 504, "1006", 1);
        assertThat(elapsed).isBetween(COMMON_TIMEOUT.minusMillis(100), COMMON_TIMEOUT.plusSeconds(2));
        await().atMost(Duration.ofSeconds(3)).until(() -> common.peerClosedCount() == 1);
        assertThat(common.receivedCount()).isEqualTo(1);
    }

    /* ===== 로그 ===== */

    @Test
    @DisplayName("성공·거절·장애 처리 로그(DEBUG)에 비밀번호, common 토큰, 게이트웨이 토큰이 없음")
    void 비밀번호와_토큰_로그_없음(CapturedOutput output) throws Exception {
        String commonToken = TestJwtTokens.validToken();
        common.script(reply(200, SUCCESS_BODY, tokenCookie(commonToken)));
        HttpResponse<String> success = login();
        String gatewayToken = objectMapper.readTree(success.body()).path("content").path("access_token").asText();
        common.script(reply(400, error("0002")));
        login();
        String invalidToken = TestJwtTokens.signedWithOtherKey();
        common.script(reply(200, SUCCESS_BODY, tokenCookie(invalidToken)));
        login();
        common.script(RawDownstreamServer.CLOSE);
        login();

        assertThat(common.receivedCount()).isEqualTo(4);
        assertThat(gatewayToken).isNotBlank();
        // DEBUG 로그가 실제로 켜졌는지
        assertThat(output.getAll()).contains("[DEBUG]");
        assertThat(output.getAll()).doesNotContain(PASSWORD)
                .doesNotContain(commonToken).doesNotContain(gatewayToken).doesNotContain(invalidToken);
    }
}
