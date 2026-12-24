package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Properties;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.RawDownstreamServer;
import com.tradegene.api_gateway.support.RawDownstreamServer.Script;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 라우트 전체 시간 제한 테스트 (짧은 제한값): 응답을 보내기 전에 시간이 지나면 504·1006, 이미 보내기 시작했으면 연결이 끊기고,
 * 두 경우 모두 하위 연결이 정리되며 하위 서비스가 받은 요청은 1건인지 확인함. 실제 130초는 RouteDeadlineRealTimeTest.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RouteDeadlineTest {

    private static final Duration DEADLINE = Duration.ofSeconds(2);

    // 제한 시간에 끝났다고 볼 위쪽 한계
    private static final Duration DEADLINE_LIMIT = Duration.ofSeconds(4);

    // 응답 헤더와 본문 첫 조각을 보낸 뒤 조각을 0.2초마다 보내 6초 넘게 끌음 → 조각 사이 간격은 늘 제한보다 짧음
    private static final Script DRIP = socket -> {
        RawDownstreamServer.write(socket, "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nTransfer-Encoding: chunked\r\n\r\n");
        for (int i = 0; i < 30; i++) {
            RawDownstreamServer.write(socket, "1\r\na\r\n");
            Thread.sleep(200);
        }
        RawDownstreamServer.write(socket, "0\r\n\r\n");
    };

    // 응답 헤더만 보내고 본문을 보내지 않음
    private static final Script HEADERS_ONLY = socket -> RawDownstreamServer.write(socket,
            "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Encoding: gzip\r\nTransfer-Encoding: chunked\r\n\r\n");

    private static RawDownstreamServer downstream;

    @LocalServerPort
    private int port;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void route(DynamicPropertyRegistry registry) {
        downstream = RawDownstreamServer.start(RawDownstreamServer.RESPOND_OK);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "deadline-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
        registry.add("gateway.route.timeout", () -> DEADLINE.toMillis() + "ms");
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    @BeforeEach
    void clear() {
        downstream.clear();
    }

    private EntityExchangeResult<byte[]> post() {
        return WebTestClient.bindToServer().baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(20))
                .build()
                .post().uri("/mock/order")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .bodyValue("order-1")
                .exchange()
                .expectBody()
                .returnResult();
    }

    private void assertTimedOut(EntityExchangeResult<byte[]> result, Duration elapsed) throws IOException {
        assertThat(result.getStatus().value()).isEqualTo(504);
        assertThat(result.getResponseHeaders().containsKey(HttpHeaders.CONTENT_ENCODING)).isFalse();
        JsonNode content = objectMapper.readTree(result.getResponseBodyContent()).path("content");
        assertThat(content.path("errorCode").asText()).isEqualTo("1006");
        assertThat(content.path("extraMessage").asText()).isEqualTo("대상 서비스 응답 시간이 초과되었습니다.");
        assertThat(elapsed).isBetween(DEADLINE.minusMillis(100), DEADLINE_LIMIT);
        assertDownstreamReceivedOnceAndClosed();
    }

    /** 하위 서비스가 받은 요청은 1건이고, 게이트웨이가 하위 연결을 끊었음. */
    private void assertDownstreamReceivedOnceAndClosed() {
        await().atMost(Duration.ofSeconds(3)).until(() -> downstream.peerClosedCount() == 1);
        assertThat(downstream.receivedCount()).isEqualTo(1);
        assertThat(downstream.connectionCount()).isLessThanOrEqualTo(1);
    }

    @Test
    @DisplayName("제한 시간 안에 온 응답은 그대로 200")
    void 제한_안_200() {
        downstream.script(socket -> {
            Thread.sleep(DEADLINE.toMillis() / 2);
            RawDownstreamServer.RESPOND_OK.handle(socket);
        });

        assertThat(post().getStatus().value()).isEqualTo(200);
        assertThat(downstream.receivedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("하위 서비스가 응답하지 않으면 제한 시간에 504·1006, 받은 요청 1건, 하위 연결은 끊김")
    void 응답_없음_504() throws IOException {
        downstream.script(RawDownstreamServer.SILENT);

        long started = System.nanoTime();
        EntityExchangeResult<byte[]> result = post();

        assertTimedOut(result, Duration.ofNanos(System.nanoTime() - started));
    }

    @Test
    @DisplayName("하위 응답 헤더만 오고 본문이 오지 않으면 아직 보내기 전이므로 504·1006이고, 하위의 본문 관련 헤더가 섞이지 않음")
    void 헤더만_온_뒤_504() throws IOException {
        downstream.script(HEADERS_ONLY);

        long started = System.nanoTime();
        EntityExchangeResult<byte[]> result = post();

        assertTimedOut(result, Duration.ofNanos(System.nanoTime() - started));
    }

    @Test
    @DisplayName("본문이 조금씩 계속 와도 제한 시간에 연결이 끊겨 정상 응답으로 끝나지 않고, 하위 연결도 끊김")
    void 본문_조금씩_제한_시간에_끊김() {
        downstream.script(DRIP);

        long started = System.nanoTime();
        assertThatThrownBy(() -> WebClient.create("http://localhost:" + port)
                .post().uri("/mock/order")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .bodyValue("order-1")
                .retrieve()
                .bodyToMono(String.class)
                .block(Duration.ofSeconds(20)))
                .hasRootCauseInstanceOf(IOException.class);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(elapsed).isBetween(DEADLINE.minusMillis(100), DEADLINE_LIMIT);
        assertDownstreamReceivedOnceAndClosed();
    }

    @Test
    @DisplayName("기본 설정의 라우트 전체 제한은 130초, 라우트 연결 제한은 10초, common 전체 제한은 5초·연결 제한은 1초")
    void 기본_제한값() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(in);
        }

        assertThat(properties.getProperty("gateway.route.timeout")).isEqualTo("130s");
        assertThat(properties.getProperty("spring.cloud.gateway.server.webflux.httpclient.connect-timeout")).isEqualTo("10000");
        assertThat(properties.getProperty("gateway.common.timeout")).isEqualTo("5s");
        assertThat(properties.getProperty("gateway.common.connect-timeout")).isEqualTo("1s");
    }
}
