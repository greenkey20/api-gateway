package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.RawDownstreamServer;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * trace_id 테스트 (TRACE-001~003): 게이트웨이가 만든 UUID 1개가 하위 요청 헤더·응답 헤더·로그의 [traceId] 칸에 같은 값으로 남는지,
 * 밖에서 온 값과 하위 서비스가 돌려준 값이 섞이지 않는지 확인함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gateway.login.enabled=true",
        "gateway.route.timeout=1s"})
@ExtendWith(OutputCaptureExtension.class)
class TraceIdTest {

    private static final String TRACE_ID = "trace_id";

    private static final String EXTERNAL_VALUE = "external-trace-value";

    private static MockDownstreamServer downstream;

    private static RawDownstreamServer common;

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) throws Exception {
        downstream = MockDownstreamServer.start()
                .stub("/mock/ok", Stub.status(200).body("ok".getBytes(StandardCharsets.UTF_8)))
                .stub("/mock/error", Stub.status(500).body("error".getBytes(StandardCharsets.UTF_8)))
                .stub("/mock/slow", Stub.status(200).delay(Duration.ofSeconds(3)))
                .stub("/mock/own-trace", Stub.status(200)
                        .header(TRACE_ID, "downstream-1").header("TRACE_ID", "downstream-2")
                        .body("ok".getBytes(StandardCharsets.UTF_8)));
        common = RawDownstreamServer.start(RawDownstreamServer.CLOSE);
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        registry.add("gateway.common.url", common::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "trace-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "trace-test-closed");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].uri", () -> "http://127.0.0.1:" + closedPort);
        registry.add("spring.cloud.gateway.server.webflux.routes[1].predicates[0]", () -> "Path=/closed/**");
    }

    @AfterAll
    static void stopServers() {
        downstream.stop();
        common.stop();
    }

    @BeforeEach
    void clear() {
        downstream.clearReceived();
        common.clear();
    }

    /* ===== 보조 ===== */

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
    }

    private HttpRequest.Builder authorized(String path) {
        return request(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken());
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** 응답의 trace_id가 정확히 1개이고 UUID임. 그 값을 돌려줌. */
    private static String traceId(HttpResponse<String> response) {
        List<String> values = response.headers().allValues(TRACE_ID);
        assertThat(values).hasSize(1);
        assertThat(UUID.fromString(values.get(0))).hasToString(values.get(0));
        return values.get(0);
    }

    private HttpResponse<String> login() throws Exception {
        return send(request("/api/user/login")
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .header(TRACE_ID, EXTERNAL_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("{\"user_defined_field\":\"E12345\",\"password\":\"test-only\"}")));
    }

    /* ===== 하위 요청·응답 ===== */

    @ParameterizedTest(name = "{0}")
    @DisplayName("TRACE-001·002 밖에서 온 trace_id는 대소문자·개수와 관계없이 버리고, 하위가 받은 값 1개와 응답 값 1개가 같음")
    @ValueSource(strings = {"trace_id", "TRACE_ID", "Trace_Id"})
    void 외부_값_덮어쓰기(String headerName) throws Exception {
        HttpResponse<String> response = send(authorized("/mock/ok")
                .header(headerName, EXTERNAL_VALUE).header(headerName, EXTERNAL_VALUE + "-2"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(downstream.receivedCount()).isEqualTo(1);
        assertThat(downstream.receivedRequests().get(0).headers().get(TRACE_ID)).containsExactly(traceId(response));
    }

    @Test
    @DisplayName("요청마다 다른 trace_id를 만듦")
    void 요청마다_다름() throws Exception {
        assertThat(traceId(send(authorized("/mock/ok")))).isNotEqualTo(traceId(send(authorized("/mock/ok"))));
    }

    @Test
    @DisplayName("하위 서비스가 trace_id를 돌려줘도 응답에는 게이트웨이 값 1개만 있음")
    void 하위_응답_헤더_중복_없음() throws Exception {
        HttpResponse<String> response = send(authorized("/mock/own-trace"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(downstream.receivedRequests().get(0).headers().get(TRACE_ID)).containsExactly(traceId(response));
    }

    static Stream<Arguments> otherResponses() {
        return Stream.of(
                Arguments.of("인증 실패", "GET", "/mock/ok", false, 401),
                Arguments.of("경로 없음", "GET", "/no-such-path", false, 404),
                Arguments.of("허용하지 않는 메서드", "POST", "/metrics/health", false, 405),
                Arguments.of("하위 서비스 오류", "GET", "/mock/error", true, 500),
                Arguments.of("연결 실패", "GET", "/closed/x", true, 503),
                Arguments.of("시간 초과", "GET", "/mock/slow", true, 504),
                Arguments.of("헬스 체크", "GET", "/metrics/health", false, 200));
    }

    @ParameterizedTest(name = "{0} → {4}")
    @DisplayName("TRACE-003 거절·오류 응답에도 trace_id가 1개 있음")
    @MethodSource("otherResponses")
    void 거절_오류_응답(String name, String method, String path, boolean withToken, int status) throws Exception {
        HttpResponse<String> response = send((withToken ? authorized(path) : request(path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .header(TRACE_ID, EXTERNAL_VALUE));

        assertThat(response.statusCode()).isEqualTo(status);
        traceId(response);
    }

    @Test
    @DisplayName("TRACE-003 CORS 거절(403) 응답에도 trace_id가 1개 있음")
    void CORS_거절_응답() throws Exception {
        HttpResponse<String> response = send(request("/mock/ok")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header(HttpHeaders.ORIGIN, "http://screen.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "DELETE"));

        assertThat(response.statusCode()).isEqualTo(403);
        traceId(response);
    }

    /* ===== common 로그인 호출 ===== */

    @Test
    @DisplayName("common 로그인 호출에 보낸 trace_id 1개와 로그인 응답의 값이 같음")
    void common_호출() throws Exception {
        common.script(socket -> RawDownstreamServer.respond(socket, 200, "application/json",
                List.of("Set-Cookie: test_token=" + TestJwtTokens.validToken()), "{\"status\":\"success\",\"content\":{}}"));

        HttpResponse<String> response = login();

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(common.receivedCount()).isEqualTo(1);
        assertThat(common.receivedRequests().get(0).headers().get(TRACE_ID)).containsExactly(traceId(response));
    }

    /* ===== 로그의 [traceId] 칸 ===== */

    @Test
    @DisplayName("common 호출 실패 로그와 전역 예외 처리기 로그의 [traceId] 칸이 응답의 trace_id와 같음")
    void 로그_칸(CapturedOutput output) throws Exception {
        common.script(RawDownstreamServer.CLOSE);

        HttpResponse<String> response = login();

        assertThat(response.statusCode()).isEqualTo(503);
        String column = "[ERROR] [" + traceId(response) + "] ";
        for (String message : List.of("common 로그인 호출 실패", "게이트웨이 오류 method=POST path=/api/user/login")) {
            assertThat(output.getOut().lines().filter(line -> line.contains(message)).toList())
                    .singleElement().asString().contains(column);
        }
    }
}
