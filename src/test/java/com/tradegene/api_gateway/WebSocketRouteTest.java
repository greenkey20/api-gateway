package com.tradegene.api_gateway;

import static com.tradegene.api_gateway.support.TestSessionCookies.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.tradegene.api_gateway.support.TestJwtTokens;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakeException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.WebsocketClientSpec;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.WebsocketServerSpec;
import reactor.netty.http.websocket.WebsocketInbound;
import reactor.netty.http.websocket.WebsocketOutbound;

/**
 * 웹소켓 라우트 테스트: 연결할 때의 인증과 Origin 확인(거절은 101 전에), 하위 서비스가 받는 헤더, 메시지 전달과 크기,
 * 라우트 전체 시간 제한이 지나도 연결이 유지되는지, 연결이 닫힐 때 접근 로그가 1줄 남는지 확인함. 하위 서비스는 받은 메시지를 되돌려 주는 테스트 서버로 대신함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class WebSocketRouteTest {

    private static final String ORIGIN = "http://screen.example";

    // 화면이 부르는 경로 (앞의 두 칸을 떼면 하위 서비스의 /socket)
    private static final String SOCKET = "/app/websocket/socket";

    private static final String LOG_SOCKET = "/app/websocket/log";

    private static final Duration DEADLINE = Duration.ofMillis(1_500);

    private static final int MAX_FRAME = 2 * 1024 * 1024;

    private static final Queue<HttpHeaders> RECEIVED = new ConcurrentLinkedQueue<>();

    private static DisposableServer downstream;

    @LocalServerPort
    private int port;

    @Autowired
    private MeterRegistry meterRegistry;

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        downstream = HttpServer.create().host("127.0.0.1").port(0)
                .route(routes -> routes
                        .ws("/socket", WebSocketRouteTest::answer, serverSpec())
                        // 접근 로그 테스트 전용: 앞 테스트의 연결이 늦게 닫혀도 줄이 섞이지 않음
                        .ws("/log", WebSocketRouteTest::answer, serverSpec())
                        .get("/slow", (request, response) -> Mono.never()))
                .bindNow();
        String prefix = "spring.cloud.gateway.server.webflux.routes";
        registry.add(prefix + "[0].id", () -> "websocket");
        registry.add(prefix + "[0].uri", () -> "http://127.0.0.1:" + downstream.port());
        registry.add(prefix + "[0].predicates[0]", () -> "Path=/app/websocket/**");
        registry.add(prefix + "[0].filters[0]", () -> "StripPrefix=2");
        // 아무도 듣지 않는 주소 (하위 서비스가 꺼진 경우)
        registry.add(prefix + "[1].id", () -> "down");
        registry.add(prefix + "[1].uri", () -> "http://127.0.0.1:1");
        registry.add(prefix + "[1].predicates[0]", () -> "Path=/app/down/**");
        registry.add(prefix + "[1].filters[0]", () -> "StripPrefix=2");
        registry.add("gateway.route.timeout", () -> DEADLINE.toMillis() + "ms");
    }

    /** 숫자를 받으면 그 길이의 메시지 1개를 보냄 (하위 서비스가 큰 메시지를 보내는 경우), 그 밖은 되돌려 줌 */
    private static Publisher<Void> answer(WebsocketInbound in, WebsocketOutbound out) {
        RECEIVED.add(in.headers());
        return out.sendString(in.aggregateFrames(MAX_FRAME).receive().asString()
                .map(text -> text.matches("[0-9]+") ? "y".repeat(Integer.parseInt(text)) : text));
    }

    private static WebsocketServerSpec serverSpec() {
        return WebsocketServerSpec.builder().protocols("v12.stomp").maxFramePayloadLength(MAX_FRAME).build();
    }

    @AfterAll
    static void stopDownstream() {
        downstream.disposeNow();
    }

    @BeforeEach
    void clear() {
        RECEIVED.clear();
    }

    private HttpClient.WebsocketSender client(String cookie, String origin) {
        return HttpClient.create()
                .headers(headers -> {
                    if (cookie != null) {
                        headers.set("Cookie", cookie);
                    }
                    if (origin != null) {
                        headers.set("Origin", origin);
                    }
                    headers.set("user_id", "999");
                })
                .websocket(WebsocketClientSpec.builder().protocols("v12.stomp").maxFramePayloadLength(MAX_FRAME).build())
                .uri("ws://localhost:" + port + SOCKET);
    }

    /** 연결해서 messages를 gap 간격으로 보내고, 같은 수의 답을 받음. */
    private List<String> exchange(HttpClient.WebsocketSender sender, Duration gap, String... messages) {
        return ((HttpClient.WebsocketReceiver<?>) sender)
                .handle((in, out) -> out.sendString(Flux.just(messages).concatMap(m -> Mono.just(m).delaySubscription(gap)))
                        .then()
                        .thenMany(Flux.<String>empty())
                        .mergeWith(in.aggregateFrames(MAX_FRAME).receive().asString().take(messages.length)))
                .collectList()
                .block(Duration.ofSeconds(20));
    }

    private void assertRejected(String cookie, String origin, int status) {
        Throwable thrown = catchThrowable(() -> exchange(client(cookie, origin), Duration.ZERO, "hello"));
        assertThat(thrown).as("거절되어야 함").isNotNull();
        Throwable cause = thrown instanceof WebSocketClientHandshakeException ? thrown : thrown.getCause();
        assertThat(cause).isInstanceOfSatisfying(WebSocketClientHandshakeException.class,
                e -> assertThat(e.response().status().code()).isEqualTo(status));
        assertThat(RECEIVED).isEmpty();
    }

    @Test
    @DisplayName("정상 세션 쿠키 + 허용한 Origin: 연결되고 메시지가 오가며, 하위는 세션의 신원 헤더를 받고 쿠키는 받지 않음")
    void 연결과_메시지() {
        List<String> answers = exchange(client(chunked(NAME, validToken(), 2) + "; theme=dark", ORIGIN), Duration.ZERO, "a", "b");

        assertThat(answers).containsExactly("a", "b");
        assertThat(RECEIVED).hasSize(1);
        HttpHeaders headers = RECEIVED.peek();
        assertThat(headers.getAll("user_id")).containsExactly(String.valueOf(USER_ID));
        assertThat(headers.getAll("employee_number")).containsExactly(EMPLOYEE_NUMBER);
        assertThat(headers.getAll("trace_id")).hasSize(1);
        assertThat(headers.getAll("Cookie")).containsExactly("theme=dark");
        assertThat(headers.get("Sec-WebSocket-Protocol")).contains("v12.stomp");
    }

    @Test
    @DisplayName("쿠키 없음·만료·변조는 101 전에 401, 허용하지 않은 Origin은 101 전에 403")
    void 연결_전에_거절() {
        assertRejected(null, ORIGIN, 401);
        assertRejected(cookie(encrypt(issued(sessionSeconds() + 30))), ORIGIN, 401);
        assertRejected(cookie(tampered(3)), ORIGIN, 401);
        assertRejected(cookie(validToken()), "http://evil.example", 403);
        assertRejected("test_token=" + TestJwtTokens.validToken(), "http://evil.example", 403);
    }

    @Test
    @DisplayName("하위 서비스가 보낸 64KB 넘는 메시지 1개도 그대로 옴")
    void 큰_메시지() {
        List<String> answers = exchange(client(cookie(validToken()), ORIGIN), Duration.ZERO, "300000");

        assertThat(answers).hasSize(1);
        assertThat(answers.get(0)).hasSize(300_000);
    }

    @Test
    @DisplayName("라우트 전체 시간 제한이 지나도 웹소켓 연결은 유지됨 (제한은 연결을 맺을 때까지만 잼)")
    void 시간_제한_뒤에도_유지() {
        List<String> answers = exchange(client(cookie(validToken()), ORIGIN), DEADLINE.multipliedBy(2), "a", "b");

        assertThat(answers).containsExactly("a", "b");
    }

    @Test
    @DisplayName("하위 서비스가 꺼져 있으면 101로 연결된 뒤 메시지 없이 바로 끊김 (화면이 다시 연결을 시도함)")
    void 하위_서비스_꺼짐() {
        HttpClient.WebsocketSender sender = client(cookie(validToken()), ORIGIN).uri("ws://localhost:" + port + "/app/down/socket");

        List<String> answers = exchange(sender, Duration.ZERO, "a");

        assertThat(answers).isEmpty();
        assertThat(RECEIVED).isEmpty();
        // 101로 답한 뒤에 하위 서비스에 연결하므로, 꺼져 있어도 라이브러리 지표에는 200으로 남음
        assertThat(downstreamTimer("down").count()).isEqualTo(1);
    }

    /** netty 클라이언트는 Origin이 없으면 스스로 채움 → 소켓으로 직접 보냄 */
    @Test
    @DisplayName("세션 쿠키로 온 웹소켓에 Origin이 없으면 101 전에 403, Bearer면 Origin이 없어도 연결됨")
    void Origin_없는_연결() throws IOException {
        assertThat(handshakeStatus("Cookie: " + cookie(validToken()))).isEqualTo("HTTP/1.1 403 Forbidden");
        assertThat(RECEIVED).isEmpty();
        assertThat(handshakeStatus("Authorization: Bearer " + TestJwtTokens.validGatewayToken()))
                .isEqualTo("HTTP/1.1 101 Switching Protocols");
        // 게이트웨이는 하위 서비스에 연결하기 전에 101로 답함 → 다음 테스트와 섞이지 않게 하위 연결을 기다림
        await().atMost(Duration.ofSeconds(3)).until(() -> RECEIVED.size() == 1);
    }

    @Test
    @DisplayName("웹소켓 연결에서도 Connection에 적은 신원 헤더와 trace_id가 하위까지 감")
    void Connection에_적은_헤더_유지() throws IOException {
        for (String connection : List.of("Upgrade, user_id, employee_number, trace_id",
                "USER_ID, upgrade, Employee_Number, Trace_Id",
                "\"x, user_id\", \"y, employee_number\", \"z, trace_id\", Upgrade")) {
            RECEIVED.clear();

            assertThat(handshakeStatus(connection, "Authorization: Bearer " + TestJwtTokens.validToken())).as(connection)
                    .isEqualTo("HTTP/1.1 101 Switching Protocols");

            await().atMost(Duration.ofSeconds(10)).until(() -> RECEIVED.size() == 1);
            HttpHeaders headers = RECEIVED.peek();
            assertThat(headers.getAll("user_id")).as(connection).containsExactly(TestJwtTokens.USER_ID);
            assertThat(headers.getAll("employee_number")).as(connection).containsExactly(TestJwtTokens.EMPLOYEE_NUMBER);
            assertThat(headers.getAll("trace_id")).as(connection).hasSize(1);
        }
    }

    private String handshakeStatus(String credentialHeader) throws IOException {
        return handshakeStatus("Upgrade", credentialHeader);
    }

    private String handshakeStatus(String connection, String credentialHeader) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write(("GET " + SOCKET + " HTTP/1.1\r\nHost: localhost\r\nConnection: " + connection + "\r\n"
                    + "Upgrade: websocket\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                    + "Sec-WebSocket-Protocol: v12.stomp\r\n" + credentialHeader + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)).readLine();
        }
    }

    @Test
    @DisplayName("접근 로그는 연결이 닫힐 때 1줄: 상태 101, 시간 = 연결이 열려 있던 시간. 쿠키 값은 로그에 없음")
    void 접근_로그(CapturedOutput output) throws InterruptedException {
        String token = validToken();
        exchange(client(cookie(token), ORIGIN).uri("ws://localhost:" + port + LOG_SOCKET), Duration.ofMillis(500), "a", "b");

        await().atMost(Duration.ofSeconds(3)).until(() -> !accessLines(output).isEmpty());
        // 늦게 한 줄이 더 나오지 않는지 봄
        Thread.sleep(300);
        assertThat(accessLines(output)).singleElement().asString()
                .contains("route=websocket status=101 ", "userId=" + USER_ID + " ", "end=complete");
        long elapsedMs = Long.parseLong(accessLines(output).get(0).replaceAll(".* elapsedMs=([0-9]+) .*", "$1"));
        assertThat(elapsedMs).isGreaterThanOrEqualTo(1_000);
        // 연결이 열려 있던 시간은 지연이 아니므로 지표에 넣지 않음
        assertThat(meterRegistry.find("api-gateway.requests").tag("status", "101").timer()).isNull();
        // 라이브러리 지표에는 연결을 맺은 시간만 200으로 남음
        assertThat(downstreamTimer("websocket").max(TimeUnit.MILLISECONDS)).isLessThan(1_000);
        assertThat(output.getAll()).doesNotContain(token);
    }

    private Timer downstreamTimer(String routeId) {
        return meterRegistry.get("spring.cloud.gateway.requests").tag("routeId", routeId).tag("httpStatusCode", "200").timer();
    }

    private List<String> accessLines(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains("access method=GET uri=" + LOG_SOCKET + " ")).toList();
    }

    @Test
    @DisplayName("웹소켓 라우트라도 일반 HTTP 요청에는 시간 제한이 걸려 504")
    void 웹소켓_라우트의_일반_요청은_제한() {
        Integer status = HttpClient.create()
                .headers(headers -> headers.set("Cookie", cookie(validToken())))
                .get().uri("http://localhost:" + port + "/app/websocket/slow")
                .responseSingle((response, body) -> Mono.just(response.status().code()))
                .block(Duration.ofSeconds(10));

        assertThat(status).isEqualTo(504);
    }
}
