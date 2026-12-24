package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.ReceivedRequest;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 정적 라우트 전달 테스트: 테스트 안에서만 정한 라우트로 하위 서비스(목 서버) 응답이 바뀌지 않고 전달되는지,
 * 하위 서비스가 멈추거나 늦을 때 게이트웨이가 공통 응답 형식(ApiResponse)의 5xx 오류를 정한 시간 안에 돌려주는지 확인함.
 * 라우트는 @DynamicPropertySource로만 넣음 (기본 설정 application.properties에는 라우트를 두지 않음).
 * 실제 포트에 HTTP로 붙는 클라이언트를 씀 → 요청이 실제 서버 이벤트 루프(webflux-http-nio-…)에서 처리됨.
 * 연결 거절 = 503·1005, 응답 시간 초과 = 504·1006이고 응답에 하위 주소가 나오지 않음.
 * 모든 라우트에 인증 필터가 걸리므로 요청마다 유효한 테스트 토큰(Bearer)을 붙임 (인증 자체는 CommonJwtAuthenticationTest).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StaticRouteForwardingTest {

    // 테스트에서 정한 하위 응답 시간 제한. 하위 지연(SLOW_DELAY)보다 충분히 짧게 둠
    private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(1);

    private static final Duration SLOW_DELAY = Duration.ofSeconds(5);

    // 응답 시간 제한 경우에 게이트웨이가 응답해야 하는 시간 (제한 1초 + 여유)
    private static final Duration TIMEOUT_CASE_LIMIT = Duration.ofSeconds(4);

    private static final String KOREAN_JSON =
            "{\"status\":\"success\",\"content\":{\"item_name\":\"국고채 3년\",\"memo\":\"한글 본문 ✓\"}}";

    private static final String RAW_QUERY = "name=%ED%95%9C%EA%B8%80&size=10";

    // 비교에서 빼는 헤더:
    // - hop-by-hop(Connection·Keep-Alive·Transfer-Encoding·TE·Trailer·Upgrade·Proxy-*): 연결 구간마다 다시 정해지는 헤더라 전달 대상이 아님 (RFC 9110 7.6.1)
    // - Content-Length: 게이트웨이가 본문을 흘려보내며 chunked로 바꿀 수 있음 → 본문 바이트를 직접 비교함
    // - CORS(Access-Control-*·Vary): 게이트웨이 CORS 처리가 붙이거나 중복을 없앰 (CorsTest에서 따로 확인)
    private static final Set<String> NOT_COMPARED_HEADERS = Set.of(
            "connection", "keep-alive", "transfer-encoding", "te", "trailer", "upgrade",
            "proxy-authenticate", "proxy-authorization", "content-length", "vary");

    private static MockDownstreamServer mockDownstream;

    // 포트만 잡아 두고 연결을 받지 않는 소켓 (bind만 하고 listen하지 않음) = 멈춘 하위 서비스.
    // 테스트 동안 포트를 쥐고 있어 다른 서버가 임의 포트로 같은 번호를 받지 못함 → 연결은 늘 거절됨
    private static Socket notListeningPort;

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void staticRoutes(DynamicPropertyRegistry registry) {
        mockDownstream = MockDownstreamServer.start()
                .stub("/mock/items", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json;charset=UTF-8")
                        .header("X-Mock-Trace", "mock-trace-1")
                        .header("X-Mock-Count", "2")
                        .body(KOREAN_JSON.getBytes(StandardCharsets.UTF_8)))
                .stub("/mock/not-found", Stub.status(404)
                        .header(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8")
                        .header("X-Mock-Kind", "not-found")
                        .body("하위 서비스: 없음".getBytes(StandardCharsets.UTF_8)))
                .stub("/mock/server-error", Stub.status(500)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .header("X-Mock-Kind", "server-error")
                        .body("{\"error\":\"하위 내부 오류\"}".getBytes(StandardCharsets.UTF_8)))
                .stub("/slow/x", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body("{}".getBytes(StandardCharsets.UTF_8))
                        .delay(SLOW_DELAY));

        try {
            notListeningPort = new Socket();
            notListeningPort.bind(new InetSocketAddress("127.0.0.1", 0));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String stoppedBaseUrl = "http://127.0.0.1:" + notListeningPort.getLocalPort();

        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "forward-test-mock");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", mockDownstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].id", () -> "forward-test-stopped");
        registry.add("spring.cloud.gateway.server.webflux.routes[1].uri", () -> stoppedBaseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[1].predicates[0]", () -> "Path=/stopped/**");
        registry.add("spring.cloud.gateway.server.webflux.routes[2].id", () -> "forward-test-slow");
        registry.add("spring.cloud.gateway.server.webflux.routes[2].uri", mockDownstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[2].predicates[0]", () -> "Path=/slow/**");
        // 하위 응답 시간 제한 (spring-cloud-gateway-server 4.3.5 설정 메타데이터의 키, 형식 Duration)
        registry.add("spring.cloud.gateway.server.webflux.httpclient.response-timeout", RESPONSE_TIMEOUT::toString);
    }

    @AfterAll
    static void stopMockDownstream() throws IOException {
        if (mockDownstream != null) {
            mockDownstream.stop();
        }
        if (notListeningPort != null) {
            notListeningPort.close();
        }
    }

    @BeforeEach
    void bindToServer() {
        webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(15))
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .build();
        mockDownstream.clearReceived();
    }

    private URI gatewayUri(String pathAndQuery) {
        return URI.create("http://localhost:" + port + pathAndQuery);
    }

    /** 하위 응답 헤더 중 비교 대상(hop-by-hop·Content-Length·CORS 제외)이 게이트웨이 응답에 같은 값으로 있는지. */
    private static void assertForwardedHeaders(HttpHeaders gatewayHeaders, List<String[]> downstreamHeaders) {
        for (String[] header : downstreamHeaders) {
            String name = header[0].toLowerCase(Locale.ROOT);
            if (NOT_COMPARED_HEADERS.contains(name) || name.startsWith("access-control-")) {
                continue;
            }
            assertThat(gatewayHeaders.get(header[0])).as("헤더 %s (전체: %s)", header[0], gatewayHeaders)
                    .containsExactly(header[1]);
        }
    }

    @Test
    @DisplayName("200 한글 UTF-8 JSON 응답은 상태·본문 바이트·Content-Type·업무 헤더가 그대로이고 목 서버가 받은 경로·질의가 같음")
    void 정상_응답_그대로_전달() {
        EntityExchangeResult<byte[]> result = webTestClient.get().uri(gatewayUri("/mock/items?" + RAW_QUERY))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult();

        HttpHeaders headers = result.getResponseHeaders();
        assertThat(result.getResponseBodyContent()).isEqualTo(KOREAN_JSON.getBytes(StandardCharsets.UTF_8));
        assertThat(headers.getFirst(HttpHeaders.CONTENT_TYPE)).isEqualTo("application/json;charset=UTF-8");
        assertForwardedHeaders(headers, List.of(
                new String[]{HttpHeaders.CONTENT_TYPE, "application/json;charset=UTF-8"},
                new String[]{"X-Mock-Trace", "mock-trace-1"},
                new String[]{"X-Mock-Count", "2"}));

        assertThat(mockDownstream.receivedCount()).isEqualTo(1);
        ReceivedRequest received = mockDownstream.receivedRequests().get(0);
        assertThat(received.method()).isEqualTo("GET");
        assertThat(received.path()).isEqualTo("/mock/items");
        assertThat(received.query()).isEqualTo(RAW_QUERY);
    }

    static Stream<Arguments> downstreamErrors() {
        return Stream.of(
                Arguments.of("/mock/not-found", 404, "text/plain;charset=UTF-8", "not-found", "하위 서비스: 없음"),
                Arguments.of("/mock/server-error", 500, "application/json", "server-error", "{\"error\":\"하위 내부 오류\"}"));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("하위 서비스의 404·500 응답은 상태·본문·Content-Type이 게이트웨이 오류 형식으로 바뀌지 않고 그대로 전달됨")
    @MethodSource("downstreamErrors")
    void 하위_오류_응답_그대로_전달(String path, int status, String contentType, String kind, String body) {
        EntityExchangeResult<byte[]> result = webTestClient.get().uri(gatewayUri(path))
                .exchange()
                .expectStatus().isEqualTo(status)
                .expectBody()
                .returnResult();

        assertThat(result.getResponseBodyContent()).isEqualTo(body.getBytes(StandardCharsets.UTF_8));
        assertForwardedHeaders(result.getResponseHeaders(), List.of(
                new String[]{HttpHeaders.CONTENT_TYPE, contentType},
                new String[]{"X-Mock-Kind", kind}));
        assertThat(mockDownstream.receivedCount()).isEqualTo(1);
    }

    /** 게이트웨이가 만든 오류인지: 정한 상태·코드, 공통 응답 형식(status=error), extraMessage는 고정 문구, 하위 주소 없음. */
    private void assertGatewayServerError(EntityExchangeResult<byte[]> result, ErrorInfo errorInfo) throws Exception {
        assertThat(result.getStatus().value()).isEqualTo(errorInfo.getHttpStatus().value());
        JsonNode root = objectMapper.readTree(result.getResponseBodyContent());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo(errorInfo.getCode());
        assertThat(root.path("content").path("extraMessage").asText()).isEqualTo(errorInfo.getMessage());
        assertThat(root.toString()).doesNotContain("127.0.0.1");
    }

    @Test
    @DisplayName("하위 서비스가 멈춰 연결을 받지 않으면 503·1005·공통 응답 형식 오류")
    void 하위_중지_5xx() throws Exception {
        EntityExchangeResult<byte[]> result = webTestClient.get().uri(gatewayUri("/stopped/x"))
                .exchange()
                .expectBody()
                .returnResult();

        // 연결 거절까지 걸리는 시간은 OS마다 달라 시간은 보지 않고 상태·형식만 봄
        assertGatewayServerError(result, ErrorInfo.ERROR_1005);
    }

    @Test
    @DisplayName("하위 응답이 응답 시간 제한보다 늦으면 제한 시각 뒤 정한 시간 안에 504·1006·공통 응답 형식 오류")
    void 하위_응답_시간_초과_5xx() throws Exception {
        long started = System.nanoTime();
        EntityExchangeResult<byte[]> result = webTestClient.get().uri(gatewayUri("/slow/x"))
                .exchange()
                .expectBody()
                .returnResult();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertGatewayServerError(result, ErrorInfo.ERROR_1006);
        // 제한(1초)이 실제로 걸려서 끝났는지(바로 실패한 것이 아닌지)와 하위 지연(5초)을 기다리지 않았는지
        assertThat(elapsed).isGreaterThanOrEqualTo(RESPONSE_TIMEOUT.minusMillis(100)).isLessThan(TIMEOUT_CASE_LIMIT);
        assertThat(mockDownstream.receivedCount()).isEqualTo(1);
    }
}
