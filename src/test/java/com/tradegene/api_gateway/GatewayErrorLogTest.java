package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;

import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.RawDownstreamServer;
import com.tradegene.api_gateway.support.RawDownstreamServer.Script;
import com.tradegene.api_gateway.support.TestJwtTokens;

import reactor.core.publisher.Mono;

/**
 * 전역 예외 처리기 로그 테스트 (ADR-022): 4xx 업무 거절 = WARN 1줄(스택 없음), 5xx = ERROR + 스택,
 * 프레임워크 4xx = WARN 1줄, 경로 없음(404) = 처리기 로그 없음(접근 로그만), 토큰·쿠키 값과 쿼리 문자열은 로그에 남지 않음.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@ExtendWith(OutputCaptureExtension.class)
class GatewayErrorLogTest {

    private static final String TOKEN_TEXT = "test-only-token-value";

    private static final String COOKIE_TEXT = "test-only-cookie-value";

    @Autowired
    private WebTestClient webTestClient;

    @LocalServerPort
    private int port;

    @TestConfiguration
    static class LogRoutes {

        @Bean
        RouterFunction<ServerResponse> logTestRoutes() {
            return route(RequestPredicates.GET("/test-log/forbidden"),
                    request -> Mono.error(new DomainException(ErrorInfo.ERROR_1002)))
                    .andRoute(RequestPredicates.GET("/test-log/domain-server"),
                            request -> Mono.error(new DomainException(ErrorInfo.ERROR_9999)))
                    .andRoute(RequestPredicates.GET("/test-log/runtime"),
                            request -> Mono.error(new RuntimeException("test-log-runtime")));
        }
    }

    private static final String QUERY = "?name=query-value";

    // 응답 헤더를 보낸 뒤 본문을 조금씩 보내 제한 시간을 넘김
    private static final Script DRIP = socket -> {
        RawDownstreamServer.write(socket, "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nTransfer-Encoding: chunked\r\n\r\n");
        for (int i = 0; i < 50; i++) {
            RawDownstreamServer.write(socket, "1\r\na\r\n");
            Thread.sleep(100);
        }
    };

    private static RawDownstreamServer downstream;

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) throws IOException {
        downstream = RawDownstreamServer.start(RawDownstreamServer.CLOSE);
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        String prefix = "spring.cloud.gateway.server.webflux.routes";
        registry.add("gateway.route.timeout", () -> "2s");
        registry.add(prefix + "[0].id", () -> "error-log-test");
        registry.add(prefix + "[0].uri", downstream::baseUrl);
        registry.add(prefix + "[0].predicates[0]", () -> "Path=/down/**");
        registry.add(prefix + "[1].id", () -> "error-log-test-closed");
        registry.add(prefix + "[1].uri", () -> "http://127.0.0.1:" + closedPort);
        registry.add(prefix + "[1].predicates[0]", () -> "Path=/closed/**");
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    private static List<String> linesWith(CapturedOutput output, String text) {
        return output.getOut().lines().filter(line -> line.contains(text)).toList();
    }

    /** 메시지 줄 바로 다음 줄이 스택(\tat …)인지 */
    private static boolean hasStackAfter(CapturedOutput output, String text) {
        List<String> lines = output.getOut().lines().toList();
        for (int i = 0; i < lines.size() - 1; i++) {
            if (lines.get(i).contains(text)) {
                return lines.stream().skip(i + 1).limit(5).anyMatch(next -> next.startsWith("\tat "));
            }
        }
        return false;
    }

    @Test
    @DisplayName("4xx DomainException(1002)은 WARN 한 줄(메서드·경로·코드)이고 스택이 없음")
    void 업무_거절_WARN(CapturedOutput output) {
        webTestClient.get().uri("/test-log/forbidden").exchange().expectStatus().isForbidden();

        List<String> lines = linesWith(output, "path=/test-log/forbidden");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[WARN]", "요청 거절", "method=GET", "errorCode=1002");
        assertThat(hasStackAfter(output, "path=/test-log/forbidden")).isFalse();
    }

    @Test
    @DisplayName("5xx DomainException(9999)은 ERROR와 스택")
    void 도메인_5xx_ERROR(CapturedOutput output) {
        webTestClient.get().uri("/test-log/domain-server").exchange().expectStatus().is5xxServerError();

        List<String> lines = linesWith(output, "path=/test-log/domain-server");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[ERROR]", "게이트웨이 오류", "errorCode=9999");
        assertThat(hasStackAfter(output, "path=/test-log/domain-server")).isTrue();
    }

    @Test
    @DisplayName("처리하지 않은 예외는 ERROR와 스택")
    void 처리하지_않은_예외_ERROR(CapturedOutput output) {
        webTestClient.get().uri("/test-log/runtime").exchange().expectStatus().is5xxServerError();

        List<String> lines = linesWith(output, "path=/test-log/runtime");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[ERROR]", "게이트웨이 내부 오류");
        assertThat(hasStackAfter(output, "path=/test-log/runtime")).isTrue();
    }

    @Test
    @DisplayName("프레임워크 4xx(405)는 WARN 한 줄이고 스택이 없음")
    void 프레임워크_4xx_WARN(CapturedOutput output) {
        webTestClient.post().uri("/metrics/health").exchange().expectStatus().isEqualTo(405);

        List<String> lines = linesWith(output, "path=/metrics/health");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[WARN]", "요청 거절", "status=405");
        assertThat(hasStackAfter(output, "path=/metrics/health")).isFalse();
    }

    @Test
    @DisplayName("경로 없음(404)은 처리기 로그를 남기지 않음 (접근 로그 줄은 제외하고 봄)")
    void 경로_없음_처리기_로그_없음(CapturedOutput output) {
        webTestClient.get().uri("/test-log/no-such-path").exchange().expectStatus().isNotFound();

        assertThat(linesWith(output, "/test-log/no-such-path"))
                .filteredOn(line -> !line.contains("] access method=")).isEmpty();
    }

    /** 위의 webTestClient는 서버를 거치지 않음 → 응답을 보내던 중의 오류까지 보려고 실제 포트로 보냄 */
    private WebTestClient.ResponseSpec getFromServer(String uri) {
        return WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).responseTimeout(Duration.ofSeconds(20)).build()
                .get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken()).exchange();
    }

    static Stream<Arguments> downstreamFailures() {
        return Stream.of(
                Arguments.of("/closed/refused", RawDownstreamServer.CLOSE, 503, "errorCode=1005"),
                Arguments.of("/down/silent", RawDownstreamServer.SILENT, 504, "errorCode=1006"),
                Arguments.of("/down/cut", RawDownstreamServer.CLOSE, 500, "게이트웨이 내부 오류"));
    }

    @ParameterizedTest(name = "{0} → {2}")
    @DisplayName("하위 서비스 호출이 실패한 로그에 쿼리 문자열이 없음. 예외 내용은 그대로 한 번만 남음")
    @MethodSource("downstreamFailures")
    void 하위_실패_쿼리_미기록(String path, Script script, int status, String expected, CapturedOutput output) {
        downstream.script(script);

        getFromServer(path + QUERY).expectStatus().isEqualTo(status);

        assertThat(linesWith(output, " path=" + path)).singleElement().asString().contains("[ERROR]", expected);
        assertThat(linesWith(output, "The stacktrace has been enhanced by Reactor")).hasSize(1);
        // Spring이 예외에 붙이는 요청 문구. 경로는 남고 쿼리만 빠짐
        assertThat(linesWith(output, "HTTP GET \"" + path)).singleElement().asString()
                .contains("HTTP GET \"" + path + "\" [ExceptionHandlingWebHandler]");
        assertThat(output.getAll()).doesNotContain("query-value");
    }

    @ParameterizedTest
    @DisplayName("표준이 아닌 메서드 이름(소문자, 하이픈)으로 온 요청의 실패 로그에도 쿼리 문자열이 없음")
    @ValueSource(strings = {"get", "M-SEARCH"})
    void 표준이_아닌_메서드_쿼리_미기록(String method, CapturedOutput output) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(20000);
            RawDownstreamServer.write(socket, method + " /closed/refused" + QUERY + " HTTP/1.1\r\nHost: localhost\r\nConnection: close"
                    + "\r\nAuthorization: Bearer " + TestJwtTokens.validToken() + "\r\n\r\n");
            assertThat(new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).startsWith("HTTP/1.1 503 ");
        }

        assertThat(linesWith(output, "HTTP " + method + " \"/closed/refused")).singleElement().asString()
                .contains("HTTP " + method + " \"/closed/refused\" [ExceptionHandlingWebHandler]");
        assertThat(output.getAll()).doesNotContain("query-value");
    }

    @Test
    @DisplayName("응답을 보내던 중의 오류는 Spring이 직접 로그를 남김. 여기에도 쿼리 문자열이 없음")
    void 응답_중_오류_쿼리_미기록(CapturedOutput output) {
        downstream.script(DRIP);

        assertThatThrownBy(() -> getFromServer("/down/drip" + QUERY).expectBody().returnResult()).isNotNull();

        // Spring의 한 줄 다음에 reactor-netty가 같은 예외를 스택째 남김 → 둘 다 나온 뒤에 확인함
        await().atMost(Duration.ofSeconds(20)).until(() -> !linesWith(output, "ServerHttpResponse already committed").isEmpty()
                && !linesWith(output, "[ExceptionHandlingWebHandler]").isEmpty());
        assertThat(linesWith(output, "ServerHttpResponse already committed")).singleElement().asString()
                .contains("[ERROR]", "HTTP GET \"/down/drip\"");
        assertThat(output.getAll()).doesNotContain("query-value");
    }

    @Test
    @DisplayName("거절·내부 오류 로그에 Authorization·쿠키 값이 남지 않음")
    void 토큰_미기록(CapturedOutput output) {
        webTestClient.get().uri("/test-log/forbidden")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_TEXT)
                .cookie("test_token", COOKIE_TEXT)
                .exchange().expectStatus().isForbidden();
        webTestClient.get().uri("/test-log/runtime")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_TEXT)
                .cookie("test_token", COOKIE_TEXT)
                .exchange().expectStatus().is5xxServerError();

        assertThat(output.getOut()).doesNotContain(TOKEN_TEXT).doesNotContain(COOKIE_TEXT);
    }
}
