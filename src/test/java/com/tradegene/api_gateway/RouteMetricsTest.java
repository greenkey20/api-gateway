package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 라우트별 지표 테스트 (OBS-001·OBS-002): 실제 수집과 같게 /metrics/prometheus 출력을 읽어 확인함.
 * 요청 전체 = api_gateway_requests (AccessLogFilter), 하위 서비스 응답 헤더까지 = spring_cloud_gateway_requests (라이브러리).
 * 지표는 테스트끼리 쌓이므로 테스트마다 다른 라우트를 씀.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability(tracing = false)
class RouteMetricsTest {

    private static final String TOTAL = "api_gateway_requests_seconds";

    private static final String DOWNSTREAM = "spring_cloud_gateway_requests_seconds";

    private static final Duration DEADLINE = Duration.ofSeconds(2);

    private static final Duration DOWNSTREAM_DELAY = Duration.ofMillis(300);

    private static final List<String> ROUTES = List.of("orders", "users", "denied", "timeout", "delayed", "gone", "labels",
            "buckets", "methods");

    private static MockDownstreamServer downstream;

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) throws Exception {
        downstream = MockDownstreamServer.start()
                .stub("/orders/ok", Stub.status(200))
                .stub("/orders/fail", Stub.status(500))
                .stub("/users/ok", Stub.status(200))
                .stub("/timeout/x", Stub.status(200).delay(DEADLINE.multipliedBy(3)))
                .stub("/delayed/x", Stub.status(200).delay(DOWNSTREAM_DELAY))
                .stub("/gone/x", Stub.status(200).delay(DEADLINE.multipliedBy(3)))
                .stub("/labels/path-value", Stub.status(200))
                .stub("/buckets/x", Stub.status(200))
                .stub("/methods/x", Stub.status(200));
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        String prefix = "spring.cloud.gateway.server.webflux.routes";
        for (int i = 0; i < ROUTES.size(); i++) {
            String route = ROUTES.get(i);
            registry.add(prefix + "[" + i + "].id", () -> route);
            registry.add(prefix + "[" + i + "].uri", downstream::baseUrl);
            registry.add(prefix + "[" + i + "].predicates[0]", () -> "Path=/" + route + "/**");
        }
        String closed = prefix + "[" + ROUTES.size() + "]";
        registry.add(closed + ".id", () -> "closed");
        registry.add(closed + ".uri", () -> "http://127.0.0.1:" + closedPort);
        registry.add(closed + ".predicates[0]", () -> "Path=/closed/**");
        registry.add("gateway.route.timeout", () -> DEADLINE.toMillis() + "ms");
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    /* ===== 보조 ===== */

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
    }

    private HttpRequest.Builder authorized(String path) {
        return request(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken());
    }

    private int send(HttpRequest.Builder request) throws Exception {
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    /** 이름이 metric이고 labels(이름="값")가 모두 있는 줄. */
    private List<String> samples(String metric, String... labels) throws Exception {
        String body = httpClient.send(request("/metrics/prometheus").build(), HttpResponse.BodyHandlers.ofString()).body();
        return body.lines()
                .filter(line -> line.startsWith(metric + "{"))
                .filter(line -> Stream.of(labels).allMatch(line::contains))
                .toList();
    }

    /** 맞는 줄의 값을 더함. 없으면 0. */
    private double sum(String metric, String... labels) throws Exception {
        return samples(metric, labels).stream()
                .mapToDouble(line -> Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1)))
                .sum();
    }

    private static String[] total(String route, String status, String errorCode, String end) {
        return new String[] {"route=\"" + route + "\"", "status=\"" + status + "\"", "errorCode=\"" + errorCode + "\"",
                "end=\"" + end + "\""};
    }

    /** 요청 전체 지표는 응답이 도착한 직후에 기록될 수 있어 기다림. 라우트의 건수가 이것뿐인지도 봄. */
    private void assertTotalCount(int count, int routeCount, String route, String status, String errorCode, String end) {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(sum(TOTAL + "_count", total(route, status, errorCode, end))).isEqualTo(count);
            assertThat(sum(TOTAL + "_count", "route=\"" + route + "\"")).isEqualTo(routeCount);
        });
    }

    /* ===== OBS-001 ===== */

    @Test
    @DisplayName("OBS-001 라우트마다 상태별 요청 수가 따로 쌓이고, 하위 서비스가 준 500에는 오류 코드가 없음")
    void 라우트별_상태별_건수() throws Exception {
        assertThat(send(authorized("/orders/ok"))).isEqualTo(200);
        assertThat(send(authorized("/orders/ok"))).isEqualTo(200);
        assertThat(send(authorized("/orders/fail"))).isEqualTo(500);
        assertThat(send(authorized("/users/ok"))).isEqualTo(200);

        assertTotalCount(2, 3, "orders", "200", "-", "complete");
        assertTotalCount(1, 3, "orders", "500", "-", "complete");
        assertTotalCount(1, 1, "users", "200", "-", "complete");
        assertThat(sum(DOWNSTREAM + "_count", "routeId=\"orders\"", "httpStatusCode=\"200\"")).isEqualTo(2);
        assertThat(sum(DOWNSTREAM + "_count", "routeId=\"orders\"", "httpStatusCode=\"500\"")).isEqualTo(1);
        assertThat(sum(DOWNSTREAM + "_count", "routeId=\"users\"")).isEqualTo(1);
    }

    @Test
    @DisplayName("OBS-001 인증 거절(401)은 하위 서비스를 부르지 않아 요청 전체 지표에만 있음")
    void 인증_거절() throws Exception {
        assertThat(send(request("/denied/x"))).isEqualTo(401);

        assertTotalCount(1, 1, "denied", "401", "1001", "complete");
        assertThat(samples(DOWNSTREAM + "_count", "routeId=\"denied\"")).isEmpty();
    }

    @Test
    @DisplayName("OBS-001 하위 서비스 연결 실패(503)")
    void 연결_실패() throws Exception {
        assertThat(send(authorized("/closed/x"))).isEqualTo(503);

        assertTotalCount(1, 1, "closed", "503", "1005", "complete");
    }

    @Test
    @DisplayName("OBS-001 시간 초과(504)는 라이브러리 지표에 없고 요청 전체 지표에만 있음")
    void 시간_초과() throws Exception {
        assertThat(send(authorized("/timeout/x"))).isEqualTo(504);

        assertTotalCount(1, 1, "timeout", "504", "1006", "complete");
        assertThat(samples(DOWNSTREAM + "_count", "routeId=\"timeout\"")).isEmpty();
    }

    @Test
    @DisplayName("응답 전에 클라이언트가 끊으면 상태 없이 cancel로 셈")
    void 클라이언트_끊김() {
        assertThatThrownBy(() -> send(authorized("/gone/x").timeout(Duration.ofSeconds(1))))
                .isInstanceOf(HttpTimeoutException.class);

        assertTotalCount(1, 1, "gone", "-", "-", "cancel");
    }

    /* ===== OBS-002 ===== */

    @Test
    @DisplayName("OBS-002 하위 서비스가 늦으면 하위 시간이 그만큼 늘고, 요청 전체 시간은 하위 시간보다 짧지 않음")
    void 하위_시간_분리() throws Exception {
        assertThat(send(authorized("/delayed/x"))).isEqualTo(200);

        assertTotalCount(1, 1, "delayed", "200", "-", "complete");
        double downstreamSeconds = sum(DOWNSTREAM + "_sum", "routeId=\"delayed\"");
        double totalSeconds = sum(TOTAL + "_sum", "route=\"delayed\"");
        assertThat(downstreamSeconds).isGreaterThanOrEqualTo(DOWNSTREAM_DELAY.toMillis() / 1000.0);
        assertThat(totalSeconds).isGreaterThanOrEqualTo(downstreamSeconds);
    }

    /* ===== 태그와 구간 ===== */

    @Test
    @DisplayName("지표에 경로·쿼리·사용자·토큰·trace_id가 없고, 라우트가 없는 요청은 route가 -임")
    void 태그_값() throws Exception {
        String token = TestJwtTokens.validToken();
        HttpResponse<String> response = httpClient.send(request("/labels/path-value?key=query-value")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(send(request("/no-such-path-value"))).isEqualTo(404);

        assertTotalCount(1, 1, "labels", "200", "-", "complete");
        await().atMost(Duration.ofSeconds(5)).untilAsserted(
                () -> assertThat(sum(TOTAL + "_count", total("-", "404", "1003", "complete"))).isEqualTo(1));
        String traceId = response.headers().firstValue("trace_id").orElseThrow();
        for (String metric : List.of(TOTAL + "_count", DOWNSTREAM + "_count")) {
            assertThat(String.join("\n", samples(metric))).isNotEmpty()
                    .doesNotContain("path-value", "query-value", token, traceId, TestJwtTokens.EMPLOYEE_NUMBER);
        }
        // 태그 이름을 모두 비교함 → 사용자 ID 같은 태그가 늘면 실패함
        assertThat(samples(TOTAL + "_count", "route=\"labels\"")).singleElement().asString()
                .startsWith(TOTAL + "_count{application=\"api-gateway\",end=\"complete\",errorCode=\"-\",route=\"labels\",status=\"200\"} ");
    }

    @Test
    @DisplayName("두 지표 모두 지연 구간 7개와 +Inf가 나옴")
    void 지연_구간() throws Exception {
        assertThat(send(authorized("/buckets/x"))).isEqualTo(200);

        List<String> bounds = List.of("0.1", "0.3", "1.0", "3.0", "10.0", "30.0", "130.0", "+Inf");
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(samples(TOTAL + "_bucket", "route=\"buckets\"").stream().map(RouteMetricsTest::upperBound).toList())
                    .containsExactlyElementsOf(bounds);
            assertThat(samples(DOWNSTREAM + "_bucket", "routeId=\"buckets\"").stream().map(RouteMetricsTest::upperBound).toList())
                    .containsExactlyElementsOf(bounds);
        });
    }

    @Test
    @DisplayName("표준이 아닌 HTTP 메서드는 이름마다 지표가 늘지 않고 UNKNOWN 하나로 묶임")
    void 표준_아닌_메서드() throws Exception {
        for (String method : List.of("GET", "ABC1", "ABC2")) {
            assertThat(send(authorized("/methods/x").method(method, HttpRequest.BodyPublishers.noBody()))).isEqualTo(200);
        }

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(sum(DOWNSTREAM + "_count", "routeId=\"methods\"", "httpMethod=\"UNKNOWN\"")).isEqualTo(2);
            assertThat(samples(DOWNSTREAM + "_count", "routeId=\"methods\"")).hasSize(2);
        });
        assertTotalCount(3, 3, "methods", "200", "-", "complete");
    }

    private static String upperBound(String line) {
        return line.replaceAll(".*le=\"([^\"]+)\".*", "$1");
    }
}
