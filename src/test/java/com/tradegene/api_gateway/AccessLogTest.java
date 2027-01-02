package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.embedded.netty.NettyReactiveWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.WebFilter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.RawDownstreamServer;
import com.tradegene.api_gateway.support.RawDownstreamServer.Script;
import com.tradegene.api_gateway.support.TestJwtTokens;
import com.tradegene.api_gateway.web.RequestAttributes;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.netty.channel.ChannelOption;

/**
 * 접근 로그 테스트 (TRACE-004·LOG-001·LOG-003·AUTH-018): 요청이 어떻게 끝나도 정확히 1줄이고 칸 값이 맞는지,
 * 비밀번호·토큰·쿠키·쿼리·본문이 남지 않는지, LOG_LEVEL=ERROR에서도 나오는지 확인함.
 * 앞 테스트의 로그가 늦게 나와도 섞이지 않게, 이 테스트가 보낸 요청의 trace_id가 있는 줄만 셈 (경로가 같은 테스트가 여러 개임).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class AccessLogTest {

    private static final Duration DEADLINE = Duration.ofSeconds(5);

    // 다른 일로 바쁜 PC에서도 기다릴 수 있는 시간. 조건이 맞으면 바로 끝남
    private static final Duration WAIT = Duration.ofSeconds(20);

    // 요청마다 붙이는 테스트 전용 헤더. 값 = 테스트 하나(반복, 매개변수 경우마다 다름)
    private static final String TEST_CASE_HEADER = "X-Test-Case";

    // 테스트 → 그 테스트가 보내 게이트웨이에 도착한 요청의 trace_id. 응답을 받지 못하는 요청도 알 수 있음
    private static final Map<String, Queue<String>> TRACE_IDS = new ConcurrentHashMap<>();

    private static final String ROUTE = "access-test";

    private static final String LOG_LEVEL = "LOG_LEVEL";

    private static final String PASSWORD = "test-only-password-value";

    // 응답 헤더와 본문 첫 조각을 보낸 뒤 조각을 0.1초마다 보내 제한 시간을 넘김
    private static final Script DRIP = socket -> {
        RawDownstreamServer.write(socket, "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nTransfer-Encoding: chunked\r\n\r\n");
        for (int i = 0; i < 150; i++) {
            RawDownstreamServer.write(socket, "1\r\na\r\n");
            Thread.sleep(100);
        }
    };

    // 본문을 다 보내기 전에 끊음
    private static final Script CUT_BODY = socket -> {
        RawDownstreamServer.write(socket, "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 100\r\n\r\nabc");
        Thread.sleep(300);
        socket.close();
    };

    @TestConfiguration
    static class AccessLogTestConfiguration {

        /** 요청의 trace_id를 보낸 테스트별로 모음. TraceIdFilter(HIGHEST_PRECEDENCE)와 AccessLogFilter(+1) 뒤, CORS 앞 */
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE + 2)
        WebFilter traceIdCollector() {
            return (exchange, chain) -> {
                String testCase = exchange.getRequest().getHeaders().getFirst(TEST_CASE_HEADER);
                if (testCase != null) {
                    TRACE_IDS.computeIfAbsent(testCase, key -> new ConcurrentLinkedQueue<>())
                            .add(exchange.getRequiredAttribute(RequestAttributes.TRACE_ID));
                }
                return chain.filter(exchange);
            };
        }

        /** 운영체제의 보내기 버퍼를 작게 고정함 → 받는 쪽이 느리면 보내지 못한 본문이 게이트웨이 안에 남음 (기본값은 PC마다 달라 1MB 넘게 받아 줌) */
        @Bean
        WebServerFactoryCustomizer<NettyReactiveWebServerFactory> smallSendBuffer() {
            return factory -> factory.addServerCustomizers(server -> server.childOption(ChannelOption.SO_SNDBUF, 8192));
        }

        /** 본문을 읽다 끊긴 뒤 게이트웨이 코드에서 결함이 난 상황 */
        @Bean
        RouterFunction<ServerResponse> defectRoute() {
            return RouterFunctions.route(RequestPredicates.POST("/test-defect"), request -> request.bodyToMono(String.class)
                    .onErrorMap(ex -> new IllegalStateException("test-defect"))
                    .then(ServerResponse.ok().build()));
        }
    }

    private static RawDownstreamServer downstream;

    private static RawDownstreamServer common;

    @LocalServerPort
    private int port;

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private MeterRegistry meterRegistry;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    // JUnit이 테스트마다 객체를 새로 만들어 값이 겹치지 않음
    private final String testCase = UUID.randomUUID().toString();

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) throws Exception {
        downstream = RawDownstreamServer.start(RawDownstreamServer.RESPOND_OK);
        common = RawDownstreamServer.start(RawDownstreamServer.CLOSE);
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        registry.add("gateway.login.enabled", () -> "true");
        registry.add("gateway.common.url", common::baseUrl);
        registry.add("gateway.route.timeout", () -> DEADLINE.toMillis() + "ms");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> ROUTE);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/app/svc/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].filters[0]", () -> "StripPrefix=2");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "access-test-closed");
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
        downstream.clear();
        downstream.script(RawDownstreamServer.RESPOND_OK);
        common.clear();
    }

    /* ===== 보조 ===== */

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20))
                .header(TEST_CASE_HEADER, testCase);
    }

    private HttpRequest.Builder authorized(String path) {
        return request(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken());
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** 이 테스트가 보내 게이트웨이에 도착한 요청의 trace_id */
    private Collection<String> traceIds() {
        return TRACE_IDS.getOrDefault(testCase, new ConcurrentLinkedQueue<>());
    }

    /** 이 테스트의 요청이 남긴 줄만 */
    private Stream<String> ownLines(CapturedOutput output) {
        Collection<String> traceIds = traceIds();
        return output.getOut().lines().filter(line -> traceIds.stream().anyMatch(id -> line.contains("] [" + id + "] [")));
    }

    private List<String> accessLines(CapturedOutput output, String path) {
        return ownLines(output)
                .filter(line -> line.contains("] access method=") && line.contains(" uri=" + path + " "))
                .toList();
    }

    /** 전역 예외 처리기가 남긴 줄. 접근 로그보다 늦게 나올 수 있음. */
    private List<String> handlerLines(CapturedOutput output, String path) {
        return ownLines(output).filter(line -> line.contains(" path=" + path)).toList();
    }

    /** 스택이 붙었는지 볼 때 씀. 마지막 줄이면 빈 문자열 */
    private static String lineAfter(CapturedOutput output, String line) {
        List<String> lines = output.getOut().lines().toList();
        int next = lines.indexOf(line) + 1;
        return next < lines.size() ? lines.get(next) : "";
    }

    /** 접근 로그는 응답이 도착한 직후에 찍힐 수 있어 기다린 뒤, 잠시 더 기다려도 2줄이 되지 않는지 봄. */
    private String singleLine(CapturedOutput output, String path) throws InterruptedException {
        await().atMost(WAIT).until(() -> !accessLines(output, path).isEmpty());
        Thread.sleep(300);
        List<String> lines = accessLines(output, path);
        assertThat(lines).hasSize(1);
        return lines.get(0);
    }

    /** 줄 전체(시각·레벨·trace_id·칸 순서)를 비교함. elapsedMs는 숫자인지만 봄. */
    private static void assertLine(String line, String traceId, String method, String path, String route, String status,
            String userId, String errorCode, String reason, String end) {
        String fields = "access method=" + method + " uri=" + path + " route=" + route + " status=" + status
                + " elapsedMs=@ userId=" + userId + " errorCode=" + errorCode + " reason=" + reason + " end=" + end;
        String trace = traceId == null ? "[0-9a-f-]{36}" : Pattern.quote(traceId);
        assertThat(line).matches("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{6} \\[INFO\\] \\[" + trace + "\\] \\[[^\\]]+\\] "
                + Pattern.quote(fields).replace("@", "\\E\\d+\\Q") + "$");
    }

    private static String traceId(HttpResponse<String> response) {
        return response.headers().firstValue("trace_id").orElseThrow();
    }

    /** 요청을 보내고 하위 서비스가 받은 뒤 소켓을 돌려줌 (클라이언트가 먼저 끊는 경우용). */
    private Socket sendRaw(String path) throws IOException {
        return sendRaw("GET", path, "keep-alive");
    }

    private Socket sendRaw(String method, String path, String connection) throws IOException {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout((int) WAIT.toMillis());
        RawDownstreamServer.write(socket, method + " " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: " + connection
                + testCaseLine()
                + "\r\nAuthorization: Bearer " + TestJwtTokens.validToken() + "\r\n\r\n");
        await().atMost(WAIT).until(() -> downstream.receivedCount() == 1);
        return socket;
    }

    /**
     * 연결을 새로 열어 보내고 응답 뒤 닫음. 연결을 다시 쓰면 reactor-netty 결함(reactor-netty 이슈 4361)에 걸릴 수 있음:
     * 앞 요청이 정리되기 전에 온 요청을 서버가 바로 답하면, 서버가 그 연결을 더 읽지 않아 다음 요청이 시간 초과가 됨
     */
    private String getOnNewConnection(String path) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout((int) WAIT.toMillis());
            RawDownstreamServer.write(socket, "GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close" + testCaseLine() + "\r\n\r\n");
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 응답을 Content-Length만큼 받고 서버가 닫기를 기다리지 않고 바로 닫음. */
    private void closeAfterBody(String path) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout((int) WAIT.toMillis());
            RawDownstreamServer.write(socket, "GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close" + testCaseLine()
                    + "\r\nAuthorization: Bearer " + TestJwtTokens.validToken() + "\r\n\r\n");
            assertThat(readRawResponse(socket.getInputStream())).startsWith("HTTP/1.1 200 ");
        }
    }

    /** 같은 TCP 연결에 두 요청을 한 번에 보내 앞 응답 정리 중 다음 요청이 도착하는 상황을 만듦. */
    private List<String> getPipelinedResponses(String firstPath, String secondPath, String thirdPath) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout((int) WAIT.toMillis());
            String first = "GET " + firstPath + " HTTP/1.1\r\nHost: localhost\r\nConnection: keep-alive" + testCaseLine()
                    + "\r\nAuthorization: Bearer " + TestJwtTokens.validToken() + "\r\n\r\n";
            String second = "GET " + secondPath + " HTTP/1.1\r\nHost: localhost\r\nConnection: keep-alive" + testCaseLine()
                    + "\r\nAuthorization: Bearer " + TestJwtTokens.validToken() + "\r\n\r\n";
            RawDownstreamServer.write(socket, first + second);
            InputStream in = socket.getInputStream();
            String firstResponse = readRawResponse(in);
            String secondResponse = readRawResponse(in);

            String third = "GET " + thirdPath + " HTTP/1.1\r\nHost: localhost\r\nConnection: close" + testCaseLine()
                    + "\r\nAuthorization: Bearer " + TestJwtTokens.validToken() + "\r\n\r\n";
            RawDownstreamServer.write(socket, third);
            return List.of(firstResponse, secondResponse, readRawResponse(in));
        }
    }

    /** HTTP/1.1 응답 헤더와 Content-Length만큼의 본문을 읽음. */
    private static String readRawResponse(InputStream in) throws IOException {
        StringBuilder headers = new StringBuilder();
        while (!headers.toString().endsWith("\r\n\r\n")) {
            int value = in.read();
            if (value < 0 || headers.length() > 8192) {
                throw new IOException("HTTP 응답 헤더가 끝나기 전에 연결이 닫힘");
            }
            headers.append((char) value);
        }
        String headerText = headers.toString();
        int contentLength = 0;
        for (String line : headerText.split("\r\n")) {
            if (line.regionMatches(true, 0, "Content-Length:", 0, "Content-Length:".length())) {
                contentLength = Integer.parseInt(line.substring("Content-Length:".length()).trim());
            }
        }
        byte[] body = in.readNBytes(contentLength);
        if (body.length != contentLength) {
            throw new IOException("HTTP 응답 본문이 끝나기 전에 연결이 닫힘");
        }
        return headerText + new String(body, StandardCharsets.UTF_8);
    }

    /** 소켓으로 직접 보내는 요청에 붙일 헤더 줄 */
    private String testCaseLine() {
        return "\r\n" + TEST_CASE_HEADER + ": " + testCase;
    }

    /** 이 라우트의 지표 api-gateway.requests 건수. 접근 로그와 같은 시점에 기록됨 */
    private long requestCount(String status, String end) {
        return meterRegistry.find("api-gateway.requests").tag("route", ROUTE).tag("status", status).tag("end", end)
                .timers().stream().mapToLong(Timer::count).sum();
    }

    private static void readUntilClosed(Socket socket) {
        try {
            socket.getInputStream().readAllBytes();
        } catch (IOException e) {
            // 테스트가 소켓을 닫으면 끝남
        }
    }

    private HttpResponse<String> login(String employeeNumber) throws Exception {
        String body = new ObjectMapper().writeValueAsString(
                Map.of("user_defined_field", employeeNumber, "password", PASSWORD));
        return send(request("/api/user/login")
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    /* ===== 끝난 방식마다 1줄 ===== */

    @Test
    @DisplayName("TRACE-004 정상 응답: 1줄이고 uri는 라우트가 경로를 바꾸기 전 값이며 쿼리는 없음")
    void 정상(CapturedOutput output) throws Exception {
        HttpResponse<String> response = send(authorized("/app/svc/ok?key=query-value"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(downstream.receivedRequests().get(0).requestLine()).isEqualTo("GET /ok?key=query-value HTTP/1.1");
        assertLine(singleLine(output, "/app/svc/ok"), traceId(response), "GET", "/app/svc/ok", ROUTE, "200",
                TestJwtTokens.USER_ID, "-", "-", "complete");
        assertThat(output.getAll()).doesNotContain("query-value");
    }

    @Test
    @DisplayName("LOG-001 거절: 1줄에 상태·오류 코드·사유가 있고 하위 호출 0건")
    void 인증_거절(CapturedOutput output) throws Exception {
        HttpResponse<String> response = send(request("/app/svc/rejected"));

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).doesNotContain("TOKEN_MISSING");
        assertThat(downstream.receivedCount()).isZero();
        assertLine(singleLine(output, "/app/svc/rejected"), traceId(response), "GET", "/app/svc/rejected", ROUTE, "401",
                "-", "1001", "TOKEN_MISSING", "complete");
    }

    @Test
    @DisplayName("경로 없음(404): 1줄이고 route는 -")
    void 경로_없음(CapturedOutput output) throws Exception {
        HttpResponse<String> response = send(request("/access-no-such-path"));

        assertLine(singleLine(output, "/access-no-such-path"), traceId(response), "GET", "/access-no-such-path", "-", "404",
                "-", "1003", "-", "complete");
    }

    @Test
    @DisplayName("CORS 거절(403): 본문 없이 끝난 응답도 1줄")
    void CORS_거절(CapturedOutput output) throws Exception {
        HttpResponse<String> response = send(request("/app/svc/cors")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header(HttpHeaders.ORIGIN, "http://screen.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "DELETE"));

        assertThat(response.statusCode()).isEqualTo(403);
        assertLine(singleLine(output, "/app/svc/cors"), traceId(response), "OPTIONS", "/app/svc/cors", "-", "403",
                "-", "-", "-", "complete");
    }

    @Test
    @DisplayName("하위 서비스가 돌려준 500: 1줄이고 게이트웨이 오류가 아니므로 errorCode는 -")
    void 하위_오류(CapturedOutput output) throws Exception {
        downstream.script(socket -> RawDownstreamServer.respond(socket, 500, "application/json", List.of(), "{}"));

        HttpResponse<String> response = send(authorized("/app/svc/error"));

        assertLine(singleLine(output, "/app/svc/error"), traceId(response), "GET", "/app/svc/error", ROUTE, "500",
                TestJwtTokens.USER_ID, "-", "-", "complete");
    }

    @Test
    @DisplayName("하위 서비스 연결 실패: 1줄, 503·1005")
    void 연결_실패(CapturedOutput output) throws Exception {
        HttpResponse<String> response = send(authorized("/closed/x"));

        assertLine(singleLine(output, "/closed/x"), traceId(response), "GET", "/closed/x", "access-test-closed", "503",
                TestJwtTokens.USER_ID, "1005", "-", "complete");
    }

    @Test
    @DisplayName("응답 전 시간 초과: 1줄, 504·1006")
    void 응답_전_시간_초과(CapturedOutput output) throws Exception {
        downstream.script(RawDownstreamServer.SILENT);

        HttpResponse<String> response = send(authorized("/app/svc/silent"));

        assertLine(singleLine(output, "/app/svc/silent"), traceId(response), "GET", "/app/svc/silent", ROUTE, "504",
                TestJwtTokens.USER_ID, "1006", "-", "complete");
    }

    @Test
    @DisplayName("응답을 보내던 중 시간 초과: 1줄, 이미 보낸 상태 200·1006·aborted")
    void 응답_중_시간_초과(CapturedOutput output) throws Exception {
        downstream.script(DRIP);

        try (Socket socket = sendRaw("/app/svc/drip")) {
            assertLine(singleLine(output, "/app/svc/drip"), null, "GET", "/app/svc/drip", ROUTE, "200",
                    TestJwtTokens.USER_ID, "1006", "-", "aborted");
        }
    }

    @Test
    @DisplayName("하위 서비스가 본문을 보내다 끊음: 1줄, 200·aborted")
    void 하위가_본문_중_끊음(CapturedOutput output) throws Exception {
        downstream.script(CUT_BODY);

        try (Socket socket = sendRaw("/app/svc/cut")) {
            assertLine(singleLine(output, "/app/svc/cut"), null, "GET", "/app/svc/cut", ROUTE, "200",
                    TestJwtTokens.USER_ID, "-", "-", "aborted");
        }
    }

    static Stream<Arguments> goneBeforeResponse() {
        return Stream.of("GET", "HEAD").flatMap(method -> Stream.of("keep-alive", "close")
                .flatMap(connection -> Stream.of(1, 2, 3).map(round -> Arguments.of(method, connection, round))));
    }

    @ParameterizedTest(name = "{0} {1} {2}회")
    @DisplayName("응답 전에 클라이언트가 끊음: 1줄, 상태 -·cancel이고 지표도 cancel")
    @MethodSource("goneBeforeResponse")
    void 응답_전_클라이언트_끊김(String method, String connection, int round, CapturedOutput output) throws Exception {
        downstream.script(RawDownstreamServer.SILENT);
        long cancelled = requestCount("-", "cancel");

        sendRaw(method, "/app/svc/client-gone", connection).close();

        assertLine(singleLine(output, "/app/svc/client-gone"), null, method, "/app/svc/client-gone", ROUTE, "-",
                TestJwtTokens.USER_ID, "-", "-", "cancel");
        assertThat(requestCount("-", "cancel")).isEqualTo(cancelled + 1);
    }

    static Stream<Arguments> goneWhileReceiving() {
        return Stream.of("keep-alive", "close")
                .flatMap(connection -> Stream.of(1, 2, 3, 4, 5).map(round -> Arguments.of(connection, round)));
    }

    @ParameterizedTest(name = "{0} {1}회")
    @DisplayName("응답을 받던 중 클라이언트가 끊음: 응답 뒤 연결을 닫는 요청(Connection: close)도 1줄, 200·cancel이고 지표도 cancel")
    @MethodSource("goneWhileReceiving")
    void 응답_중_클라이언트_끊김(String connection, int round, CapturedOutput output) throws Exception {
        downstream.script(DRIP);
        long cancelled = requestCount("200", "cancel");

        try (Socket socket = sendRaw("GET", "/app/svc/client-gone-body", connection)) {
            InputStream in = socket.getInputStream();
            assertThat(in.readNBytes(20)).hasSize(20);
        }

        assertLine(singleLine(output, "/app/svc/client-gone-body"), null, "GET", "/app/svc/client-gone-body", ROUTE, "200",
                TestJwtTokens.USER_ID, "-", "-", "cancel");
        assertThat(requestCount("200", "cancel")).isEqualTo(cancelled + 1);
    }

    /** 300,000바이트 = 게이트웨이가 하위에서 다 받았지만 보내지 못한 것이 남는 크기, 5,000,000바이트 = 하위에서 다 받지 못하는 크기 */
    static Stream<Arguments> slowReceivers() {
        return Stream.of("keep-alive", "close")
                .flatMap(connection -> Stream.of(300_000, 5_000_000).map(size -> Arguments.of(connection, size)));
    }

    @ParameterizedTest(name = "{0} {1}바이트")
    @DisplayName("하위가 큰 본문을 한 번에 주고 클라이언트가 조금만 읽다가 끊음: 1줄, 200·cancel")
    @MethodSource("slowReceivers")
    void 느리게_받다가_끊음(String connection, int size, CapturedOutput output) throws Exception {
        downstream.script(socket -> RawDownstreamServer.write(socket,
                "HTTP/1.1 200 OK\r\nContent-Length: " + size + "\r\n\r\n" + "x".repeat(size)));

        try (Socket socket = new Socket()) {
            // 받는 쪽 버퍼를 작게 해 게이트웨이에 보내지 못한 본문이 쌓이게 함
            socket.setReceiveBufferSize(4096);
            socket.connect(new InetSocketAddress("127.0.0.1", port));
            RawDownstreamServer.write(socket, "GET /app/svc/slow-receiver HTTP/1.1\r\nHost: localhost\r\nConnection: " + connection + testCaseLine()
                    + "\r\nAuthorization: Bearer " + TestJwtTokens.validToken() + "\r\n\r\n");
            assertThat(socket.getInputStream().readNBytes(20)).hasSize(20);
            Thread.sleep(500);
        }

        assertLine(singleLine(output, "/app/svc/slow-receiver"), null, "GET", "/app/svc/slow-receiver", ROUTE, "200",
                TestJwtTokens.USER_ID, "-", "-", "cancel");
    }

    static Stream<Arguments> partialBodies() {
        // RST를 뒤에 둠: RST 뒤에 늦게 나오는 라이브러리 ERROR가 RST가 아닌 경우의 확인에 섞이지 않게 함
        return Stream.of(false, true)
                .flatMap(reset -> Stream.of("/app/svc/partial", "/api/user/login")
                        .flatMap(path -> Stream.of(0, 300)
                                .flatMap(delay -> Stream.of(1, 2, 3).map(round -> Arguments.of(path, reset, delay, round)))));
    }

    @ParameterizedTest(name = "{0} RST={1} {2}ms 뒤 {3}회")
    @DisplayName("요청 본문을 다 보내지 않고 응답 전에 클라이언트가 끊음: 1줄, 상태 -·cancel이고 오류 코드가 섞이지 않음 (요청을 읽기 전의 RST는 0줄일 수 있음)")
    @MethodSource("partialBodies")
    void 요청_본문_중_클라이언트_끊김(String path, boolean reset, int delayMs, int round, CapturedOutput output) throws Exception {
        int clientPort;
        try (Socket socket = new Socket("127.0.0.1", port)) {
            clientPort = socket.getLocalPort();
            RawDownstreamServer.write(socket, "POST " + path + " HTTP/1.1\r\nHost: localhost" + testCaseLine() + "\r\nAuthorization: Bearer "
                    + TestJwtTokens.validToken() + "\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n{\"a\":");
            if (delayMs > 0) {
                // 요청이 도착한 뒤에 끊는 경우 → 바쁜 PC에서 도착 전에 끊지 않게 함
                await().atMost(WAIT).until(() -> !traceIds().isEmpty());
                Thread.sleep(delayMs);
            }
            // RST: 읽지 않은 데이터와 관계없이 바로 끊음
            socket.setSoLinger(reset, 0);
        }

        boolean login = path.equals("/api/user/login");
        if (reset && delayMs == 0) {
            // 서버가 요청을 읽기 전에 RST가 오면 운영체제가 받은 데이터를 버림 → 요청 자체가 없어 0줄일 수 있음
            Thread.sleep(700);
            if (traceIds().isEmpty()) {
                assertThat(downstream.receivedCount()).isZero();
                assertThat(common.receivedCount()).isZero();
                return;
            }
        }
        assertLine(singleLine(output, path), null, "POST", path, login ? "-" : ROUTE, "-",
                login ? "-" : TestJwtTokens.USER_ID, "-", "-", "cancel");
        // 게이트웨이 고장이 아니므로 처리기도 ERROR를 남기지 않음. 로그인은 본문을 읽던 오류가 처리기까지 와 WARN 1줄이 남음
        if (login) {
            await().atMost(WAIT).until(() -> !handlerLines(output, path).isEmpty());
        }
        assertThat(handlerLines(output, path)).noneMatch(line -> line.contains("[ERROR]"));
        if (login) {
            assertThat(handlerLines(output, path)).singleElement().asString().contains("[WARN]", "클라이언트가 먼저 끊음", "method=POST");
            if (!reset) {
                // RST는 빼고 봄: 끊긴 연결을 정리하며 reactor-netty가 같은 오류를 한 번 더 내보내 "onErrorDropped" ERROR를 스스로 남길 수 있음
                assertThat(output.getAll()).doesNotContain("onErrorDropped");
                // 라이브러리가 남기는 다른 줄에는 trace_id가 없음 → 이 테스트의 클라이언트 포트로 찾음
                assertThat(output.getOut().lines().filter(line -> line.contains("[ERROR]") && line.contains(":" + clientPort + "]"))).isEmpty();
                assertThat(lineAfter(output, handlerLines(output, path).get(0))).doesNotStartWith("\t").doesNotContain("Exception");
            }
        }
        assertThat(downstream.receivedCount()).isZero();
        assertThat(common.receivedCount()).isZero();
    }

    @Test
    @DisplayName("클라이언트가 끊은 뒤라도 연결 오류가 아닌 예외는 처리기가 ERROR로 남김 (게이트웨이 결함을 숨기지 않음)")
    void 끊긴_뒤에_난_결함(CapturedOutput output) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            RawDownstreamServer.write(socket, "POST /test-defect HTTP/1.1\r\nHost: localhost" + testCaseLine() + "\r\nContent-Length: 100\r\n\r\nabc");
            Thread.sleep(300);
        }

        assertThat(singleLine(output, "/test-defect")).endsWith(" end=cancel");
        await().atMost(WAIT).until(() -> !handlerLines(output, "/test-defect").isEmpty());
        assertThat(handlerLines(output, "/test-defect")).singleElement().asString()
                .contains("[ERROR]", "게이트웨이 내부 오류");
    }

    @Test
    @DisplayName("응답 전에 하위 서비스가 끊음: 클라이언트 끊김으로 보지 않고 500·9999·complete")
    void 응답_전_하위_끊김(CapturedOutput output) throws Exception {
        for (Script script : List.of(RawDownstreamServer.CLOSE, RawDownstreamServer.RESET)) {
            String path = script == RawDownstreamServer.CLOSE ? "/app/svc/down-close" : "/app/svc/down-reset";
            downstream.script(script);

            HttpResponse<String> response = send(authorized(path).POST(HttpRequest.BodyPublishers.ofString("order-1")));

            assertThat(response.statusCode()).isEqualTo(500);
            assertLine(singleLine(output, path), traceId(response), "POST", path, ROUTE, "500",
                    TestJwtTokens.USER_ID, "9999", "-", "complete");
            assertThat(handlerLines(output, path)).singleElement().asString()
                    .contains("[ERROR]", "게이트웨이 내부 오류");
        }
    }

    @Test
    @DisplayName("응답을 다 읽자마자 클라이언트가 연결을 닫아도 complete (keep-alive 100회)")
    void 다_읽고_바로_닫음(CapturedOutput output) throws Exception {
        int count = 100;
        String body = "read-then-close";
        downstream.script(socket -> RawDownstreamServer.respond(socket, body));
        for (int i = 0; i < count; i++) {
            downstream.clear();
            try (Socket socket = sendRaw("/app/svc/read-close")) {
                StringBuilder received = new StringBuilder();
                while (!received.toString().endsWith("\r\n\r\n" + body)) {
                    int b = socket.getInputStream().read();
                    assertThat(b).isNotNegative();
                    received.append((char) b);
                }
            }
        }

        await().atMost(WAIT).until(() -> accessLines(output, "/app/svc/read-close").size() >= count);
        Thread.sleep(300);
        List<String> lines = accessLines(output, "/app/svc/read-close");
        assertThat(lines).hasSize(count);
        assertThat(lines.stream().filter(line -> !line.endsWith(" end=complete")).toList()).isEmpty();
    }

    @Test
    @DisplayName("다 받은 정상 응답은 여러 번 보내도 요청마다 1줄이고 cancel로 남지 않음")
    void 정상_응답은_cancel_아님(CapturedOutput output) throws Exception {
        int count = 300;
        for (int i = 0; i < count; i++) {
            assertThat(send(authorized("/app/svc/many")).statusCode()).isEqualTo(200);
            closeAfterBody("/app/svc/many-close");
            assertThat(getOnNewConnection("/metrics")).startsWith("HTTP/1.1 200 ");
        }

        await().atMost(WAIT).until(() -> accessLines(output, "/app/svc/many").size() >= count);
        Thread.sleep(300);
        assertThat(accessLines(output, "/app/svc/many")).hasSize(count).allMatch(line -> line.endsWith(" end=complete"));
        // 마지막 바이트를 받자마자 닫음 → 게이트웨이에서는 본문이나 필터가 끝나기 전에 연결이 닫힐 수 있음
        await().atMost(WAIT).until(() -> accessLines(output, "/app/svc/many-close").size() >= count);
        assertThat(accessLines(output, "/app/svc/many-close")).hasSize(count).allMatch(line -> line.endsWith(" end=complete"));
        assertThat(accessLines(output, "/metrics")).isEmpty();
    }

    /** 접근 로그만 확인함. 세 요청이 모두 하위 서비스를 거쳐 getOnNewConnection에 적은 reactor-netty 결함의 조건(바로 답하는 요청)은 만들지 않음 */
    @RepeatedTest(5)
    @DisplayName("같은 연결에 겹쳐 보낸 하위 서비스 요청도 요청마다 1줄이고 complete")
    void 같은_연결의_겹친_요청도_완료(CapturedOutput output) throws Exception {
        String firstPath = "/app/svc/pipeline-first";
        String secondPath = "/app/svc/pipeline-second";
        String thirdPath = "/app/svc/pipeline-third";
        AtomicInteger downstreamRequestCount = new AtomicInteger();
        downstream.script(socket -> {
            if (downstreamRequestCount.getAndIncrement() == 0) {
                Thread.sleep(50);
            }
            RawDownstreamServer.respond(socket, "{\"status\":\"success\",\"content\":{}}");
        });

        List<String> responses = getPipelinedResponses(firstPath, secondPath, thirdPath);

        assertThat(responses).hasSize(3).allMatch(response -> response.startsWith("HTTP/1.1 200 "));
        await().atMost(WAIT).until(() -> downstream.receivedCount() == 3);
        assertThat(singleLine(output, firstPath)).endsWith(" end=complete");
        assertThat(singleLine(output, secondPath)).endsWith(" end=complete");
        assertThat(singleLine(output, thirdPath)).endsWith(" end=complete");
    }

    static Stream<Arguments> bodyShapes() {
        return Stream.of(
                Arguments.of("GET", 200, "Content-Length: 2\r\n\r\nok"),
                Arguments.of("GET", 200, "Content-Length: 0\r\n\r\n"),
                Arguments.of("GET", 200, "Transfer-Encoding: chunked\r\n\r\n2\r\nok\r\n0\r\n\r\n"),
                Arguments.of("GET", 200, "Content-Length: 200000\r\n\r\n" + "x".repeat(200000)),
                Arguments.of("GET", 204, "\r\n"),
                Arguments.of("GET", 205, "Content-Length: 0\r\n\r\n"),
                Arguments.of("GET", 304, "\r\n"),
                Arguments.of("HEAD", 200, "Content-Length: 2\r\n\r\n"));
    }

    @ParameterizedTest(name = "[{index}] {0} {1}")
    @DisplayName("응답 모양과 관계없이, 응답 뒤 연결을 닫는 요청(Connection: close)도 끝까지 받았으면 complete")
    @MethodSource("bodyShapes")
    void 연결을_닫는_정상_응답(String method, int status, String rest, CapturedOutput output) throws Exception {
        downstream.script(socket -> RawDownstreamServer.write(socket, "HTTP/1.1 " + status + " X\r\n" + rest));

        for (String connection : List.of("close", "keep-alive")) {
            downstream.clear();
            long completed = requestCount(String.valueOf(status), "complete");
            String path = "/app/svc/shape-" + connection;
            try (Socket socket = sendRaw(method, path, connection)) {
                assertThat(new String(socket.getInputStream().readNBytes(12), StandardCharsets.US_ASCII))
                        .isEqualTo("HTTP/1.1 " + status);
                if (connection.equals("close")) {
                    socket.getInputStream().readAllBytes();
                } else {
                    // 연결이 닫히지 않아 끝을 기다릴 수 없음 → 따로 읽음. 읽지 않으면 큰 응답은 받는 쪽 버퍼가 차서
                    // 게이트웨이가 다 보내지 못하고 제한 시간에 걸릴 수 있음
                    Thread reader = new Thread(() -> readUntilClosed(socket));
                    reader.setDaemon(true);
                    reader.start();
                }
                assertLine(singleLine(output, path), null, method, path, ROUTE, String.valueOf(status),
                        TestJwtTokens.USER_ID, "-", "-", "complete");
                assertThat(requestCount(String.valueOf(status), "complete")).isEqualTo(completed + 1);
            }
        }
    }

    @Test
    @DisplayName("게이트웨이가 직접 만든 응답(로그인)도 Connection: close에서 complete")
    void 연결을_닫는_로그인(CapturedOutput output) throws Exception {
        common.script(socket -> RawDownstreamServer.respond(socket, 200, "application/json",
                List.of("Set-Cookie: test_token=" + TestJwtTokens.validToken()), "{\"status\":\"success\",\"content\":{}}"));
        String body = "{\"user_defined_field\":\"E1\",\"password\":\"" + PASSWORD + "\"}";
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout((int) WAIT.toMillis());
            RawDownstreamServer.write(socket, "POST /api/user/login HTTP/1.1\r\nHost: localhost\r\nConnection: close" + testCaseLine() + "\r\n"
                    + "Content-Type: application/json\r\nContent-Length: " + body.length() + "\r\n\r\n" + body);
            assertThat(new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).startsWith("HTTP/1.1 200");
        }

        assertLine(singleLine(output, "/api/user/login"), null, "POST", "/api/user/login", "-", "200",
                TestJwtTokens.USER_ID, "-", "-", "complete");
    }

    /* ===== 인증 실패 사유 ===== */

    static Stream<Arguments> failureReasons() {
        String valid = TestJwtTokens.validToken();
        String employee = TestJwtTokens.EMPLOYEE_NUMBER;
        Instant future = Instant.now().plus(Duration.ofHours(1));
        String authorization = HttpHeaders.AUTHORIZATION;
        String cookie = HttpHeaders.COOKIE;
        return Stream.of(
                Arguments.of("TOKEN_MISSING", List.of(cookie, "other=1")),
                Arguments.of("TOKEN_MISSING", List.of(cookie, "test_token=")),
                Arguments.of("CREDENTIAL_DUPLICATED", List.of(authorization, "Bearer " + valid, authorization, "Bearer " + valid)),
                Arguments.of("CREDENTIAL_DUPLICATED", List.of(cookie, "test_token=" + valid + "; jwt_token=" + valid)),
                Arguments.of("CREDENTIAL_DUPLICATED", List.of(cookie, "test_token=" + valid + "; test_token=" + valid)),
                Arguments.of("AUTHORIZATION_INVALID", List.of(authorization, "Basic " + valid)),
                Arguments.of("TOKEN_MALFORMED", List.of(authorization, "Bearer abc")),
                Arguments.of("ALGORITHM_NOT_ALLOWED", List.of(authorization, "Bearer " + TestJwtTokens.algNone())),
                Arguments.of("SIGNATURE_INVALID", List.of(authorization, "Bearer " + TestJwtTokens.signedWithOtherKey())),
                Arguments.of("TOKEN_EXPIRED", List.of(authorization, "Bearer "
                        + TestJwtTokens.hs512(TestJwtTokens.commonClaims(), employee, Instant.now().minusSeconds(1)))),
                Arguments.of("ISSUER_INVALID", List.of(authorization, "Bearer "
                        + TestJwtTokens.hs512(TestJwtTokens.authClaims(), employee, future))),
                Arguments.of("CLAIM_INVALID", List.of(authorization, "Bearer "
                        + TestJwtTokens.hs512(TestJwtTokens.commonClaims(), null, future))),
                Arguments.of("EMPLOYEE_NUMBER_MISSING", List.of(authorization, "Bearer " + TestJwtTokens.validAuthToken())));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("인증 실패 사유는 접근 로그에만 있고 응답은 사유와 관계없이 같음")
    @MethodSource("failureReasons")
    void 인증_실패_사유(String reason, List<String> headers, CapturedOutput output) throws Exception {
        HttpResponse<String> response = send(request("/app/svc/reason").headers(headers.toArray(String[]::new)));

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).isEqualTo("{\"status\":\"error\",\"content\":{\"errorCode\":\"1001\","
                + "\"errorMessage\":\"인증에 실패했습니다.\",\"extraMessage\":\"인증에 실패했습니다.\"}}");
        assertThat(downstream.receivedCount()).isZero();
        assertLine(singleLine(output, "/app/svc/reason"), traceId(response), "GET", "/app/svc/reason", ROUTE, "401",
                "-", "1001", reason, "complete");
    }

    /* ===== 헬스 체크·지표 ===== */

    @Test
    @DisplayName("/metrics 아래 성공은 0줄, 실패는 1줄")
    void 지표_경로(CapturedOutput output) throws Exception {
        assertThat(send(request("/metrics/health/readiness")).statusCode()).isEqualTo(200);
        assertThat(send(request("/metrics")).statusCode()).isEqualTo(200);
        HttpResponse<String> failed = send(request("/metrics/env"));

        assertLine(singleLine(output, "/metrics/env"), traceId(failed), "GET", "/metrics/env", "-", "404",
                "-", "1003", "-", "complete");
        assertThat(accessLines(output, "/metrics/health/readiness")).isEmpty();
        assertThat(accessLines(output, "/metrics")).isEmpty();
    }

    /* ===== 로그인 ===== */

    @Test
    @DisplayName("로그인 성공은 userId가 남고, 실패는 입력한 로그인 아이디도 userId도 남지 않음")
    void 로그인_userId(CapturedOutput output) throws Exception {
        common.script(socket -> RawDownstreamServer.respond(socket, 200, "application/json",
                List.of("Set-Cookie: test_token=" + TestJwtTokens.validToken()), "{\"status\":\"success\",\"content\":{}}"));
        HttpResponse<String> success = login(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThat(success.statusCode()).isEqualTo(200);
        assertLine(singleLine(output, "/api/user/login"), traceId(success), "POST", "/api/user/login", "-", "200",
                TestJwtTokens.USER_ID, "-", "-", "complete");

        common.script(socket -> RawDownstreamServer.respond(socket, 400, "application/json", List.of(),
                "{\"status\":\"error\",\"content\":{\"errorCode\":\"0002\"}}"));
        HttpResponse<String> failure = login("E-TYPED-NUMBER");
        assertThat(failure.statusCode()).isEqualTo(401);
        await().atMost(WAIT).until(() -> accessLines(output, "/api/user/login").size() == 2);
        assertLine(accessLines(output, "/api/user/login").get(1), traceId(failure), "POST", "/api/user/login", "-", "401",
                "-", "1001", "-", "complete");
        assertThat(output.getAll()).doesNotContain("E-TYPED-NUMBER");
    }

    /* ===== 기록 금지 값 ===== */

    @Test
    @DisplayName("AUTH-018 로그인·인증의 성공과 실패 뒤 출력에 비밀번호·토큰·쿠키·쿼리·서명 키·본문·헤더 값이 없음")
    void 비밀_값_없음(CapturedOutput output) throws Exception {
        String commonToken = TestJwtTokens.validToken();
        common.script(socket -> RawDownstreamServer.respond(socket, 200, "application/json",
                List.of("Set-Cookie: test_token=" + commonToken), "{\"status\":\"success\",\"content\":{}}"));
        String gatewayToken = new ObjectMapper().readTree(login(TestJwtTokens.EMPLOYEE_NUMBER).body())
                .path("content").path("access_token").asText();
        assertThat(gatewayToken).isNotBlank();
        common.script(RawDownstreamServer.CLOSE);
        assertThat(login(TestJwtTokens.EMPLOYEE_NUMBER).statusCode()).isEqualTo(503);

        downstream.script(socket -> RawDownstreamServer.respond(socket, "response-body-value"));
        String badToken = TestJwtTokens.signedWithOtherKey();
        for (String token : List.of(gatewayToken, badToken)) {
            send(request("/app/svc/secret?token=query-token-value")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .header(HttpHeaders.COOKIE, "other=cookie-value")
                    .header("X-Custom", "header-value")
                    .POST(HttpRequest.BodyPublishers.ofString("request-body-value")));
        }

        await().atMost(WAIT).until(() -> accessLines(output, "/app/svc/secret").size() == 2
                && accessLines(output, "/api/user/login").size() == 2);
        // 접근 로그는 응답이 도착한 뒤에 찍힐 수 있어 두 줄의 순서는 보지 않음
        assertThat(accessLines(output, "/app/svc/secret"))
                .anyMatch(line -> line.contains("status=200")).anyMatch(line -> line.contains("reason=SIGNATURE_INVALID"));
        assertThat(output.getAll()).doesNotContain(PASSWORD, commonToken, gatewayToken, badToken, "query-token-value",
                "cookie-value", "header-value", "request-body-value", "response-body-value", TestJwtTokens.TEST_SECRET,
                TestJwtTokens.AUTH_TEST_SECRET, TestJwtTokens.GATEWAY_TEST_SECRET);
    }

    /* ===== LOG_LEVEL ===== */

    /** 실제 기동과 같은 방식으로 logback-spring.xml을 다시 읽음 (LOG_LEVEL은 그때 한 번만 읽힘). */
    private void reloadLogging() {
        LoggingSystem loggingSystem = LoggingSystem.get(getClass().getClassLoader());
        loggingSystem.cleanUp();
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(new LoggingInitializationContext(environment), null, null);
    }

    @Test
    @DisplayName("LOG-003 LOG_LEVEL=ERROR면 처리기의 WARN은 없고 접근 로그 1줄은 나옴")
    void LOG_LEVEL_ERROR(CapturedOutput output) throws Exception {
        String before = System.getProperty(LOG_LEVEL);
        System.setProperty(LOG_LEVEL, "ERROR");
        try {
            reloadLogging();

            HttpResponse<String> response = send(request("/app/svc/log-level"));

            assertLine(singleLine(output, "/app/svc/log-level"), traceId(response), "GET", "/app/svc/log-level", ROUTE,
                    "401", "-", "1001", "TOKEN_MISSING", "complete");
            assertThat(output.getOut()).doesNotContain("path=/app/svc/log-level");
        } finally {
            // 다른 테스트에 레벨이 남지 않게 되돌림
            if (before == null) {
                System.clearProperty(LOG_LEVEL);
            } else {
                System.setProperty(LOG_LEVEL, before);
            }
            reloadLogging();
        }

        send(request("/app/svc/log-level-restored"));
        assertThat(output.getOut()).contains("path=/app/svc/log-level-restored");
    }
}
