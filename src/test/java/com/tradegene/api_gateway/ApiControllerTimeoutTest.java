package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;

/**
 * 저장 도중 DB가 답하지 않을 때: 제한 시간 안에 9999로 끝나고, DB가 돌아오면 풀의 연결 자리가 돌아와 다시 저장됨 (실제 PostgreSQL).
 * 목록 조회도 제한 시간 안에 9999로 끝남. 라우트 원천은 properties라 저장만 함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"gateway.admin.enabled=true",
        "gateway.route.source=properties", "gateway.admin.timeout=8s", "gateway.database.statement-timeout=3s",
        "gateway.database.pool.max-size=5",
        // 첫 연결은 클래스를 읽는 시간까지 더해져, 느린 디스크에서는 10초를 넘기도 함
        "gateway.database.pool.max-acquire-time=40s", "gateway.database.connect-timeout=20s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class ApiControllerTimeoutTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);

    @LocalServerPort
    private int port;

    @Autowired
    private ConnectionPool connectionPool;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    /** 연결을 미리 맺어 둠 → 재는 시간에 첫 연결 시간이 섞이지 않게 함 */
    @BeforeEach
    void reset() {
        sql("TRUNCATE tagw.apis;");
        Mono.from(connectionPool.create().block(LIMIT).close()).block(LIMIT);
        await().atMost(LIMIT).untilAsserted(() -> assertThat(register(1).get(60, TimeUnit.SECONDS).statusCode()).isEqualTo(200));
        sql("TRUNCATE tagw.apis;");
    }

    private static String sql(String sql) {
        return PostgresTestContainer.executeAsOwner(sql);
    }

    private static String rowCount() {
        return sql("SELECT count(*) FROM tagw.apis;");
    }

    /** 번호마다 서로 겹치지 않는 라우트를 등록함 */
    private CompletableFuture<HttpResponse<String>> register(int number) throws Exception {
        String service = "service-" + number;
        String body = objectMapper.writeValueAsString(Map.of("api_identification", "API%07d".formatted(number), "api_name", "테스트",
                "http_method", "ALL", "request_path", "/app/" + service + "/**", "service_name", service));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/api/register"))
                .header("Authorization", "Bearer " + TestJwtTokens.validToken()).header("Content-Type", "application/json")
                .timeout(LIMIT).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private CompletableFuture<HttpResponse<String>> scroll() {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/api/scroll?page_size=10"))
                .header("Authorization", "Bearer " + TestJwtTokens.validToken()).timeout(LIMIT).GET().build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private List<HttpResponse<String>> registerTogether(int count) throws Exception {
        List<CompletableFuture<HttpResponse<String>>> requests = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            requests.add(register(i));
        }
        List<HttpResponse<String>> responses = new ArrayList<>();
        for (CompletableFuture<HttpResponse<String>> request : requests) {
            responses.add(request.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
        }
        return responses;
    }

    private void assertSystemError(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(500);
        assertThat(objectMapper.readTree(response.body()).path("content").path("errorCode").asText()).isEqualTo("9999");
    }

    @Test
    @DisplayName("DB가 멎으면 제한 시간(8초) 무렵 모두 500·9999이고 저장되지 않음. DB가 풀리면 연결 자리가 돌아와 5건이 다시 저장됨")
    void DB가_멎음() throws Exception {
        PostgresTestContainer.pause();
        try {
            long start = System.nanoTime();
            // 풀의 최대 연결 수(5)보다 많이 보냄
            for (HttpResponse<String> response : registerTogether(7)) {
                assertSystemError(response);
            }
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofSeconds(7), Duration.ofSeconds(16));
        } finally {
            PostgresTestContainer.resume();
        }

        await().atMost(LIMIT).untilAsserted(() -> assertThat(connectionPool.getMetrics().orElseThrow().acquiredSize()).isZero());
        assertThat(rowCount()).isEqualTo("0");
        assertThat(registerTogether(5)).extracting(HttpResponse::statusCode).containsOnly(200);
        assertThat(rowCount()).isEqualTo("5");
    }

    @Test
    @DisplayName("DB가 멎으면 목록 조회도 제한 시간(8초) 무렵 500·9999이고, DB가 풀리면 다시 조회됨")
    void DB가_멎은_목록_조회() throws Exception {
        assertThat(scroll().get(LIMIT.toSeconds(), TimeUnit.SECONDS).statusCode()).isEqualTo(200);

        PostgresTestContainer.pause();
        try {
            long start = System.nanoTime();
            assertSystemError(scroll().get(LIMIT.toSeconds(), TimeUnit.SECONDS));
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofSeconds(7), Duration.ofSeconds(16));
        } finally {
            PostgresTestContainer.resume();
        }

        await().atMost(LIMIT).untilAsserted(() -> assertThat(connectionPool.getMetrics().orElseThrow().acquiredSize()).isZero());
        assertThat(scroll().get(LIMIT.toSeconds(), TimeUnit.SECONDS).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("다른 트랜잭션이 표를 계속 잠그고 있으면 SQL 제한 시간(3초) 뒤 500·9999이고 저장되지 않음. 잠금이 풀리면 저장됨")
    void 잠금이_풀리지_않음() throws Exception {
        Connection connection = connectionPool.create().block(LIMIT);
        try {
            Mono.from(connection.beginTransaction()).block(LIMIT);
            Mono.from(connection.createStatement("LOCK TABLE tagw.apis IN SHARE ROW EXCLUSIVE MODE").execute())
                    .flatMap(result -> Mono.from(result.getRowsUpdated())).block(LIMIT);

            long start = System.nanoTime();
            assertSystemError(register(1).get(LIMIT.toSeconds(), TimeUnit.SECONDS));
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(7));
        } finally {
            Mono.from(connection.rollbackTransaction()).then(Mono.from(connection.close())).block(LIMIT);
        }

        assertThat(rowCount()).isEqualTo("0");
        assertThat(register(1).get(LIMIT.toSeconds(), TimeUnit.SECONDS).statusCode()).isEqualTo(200);
    }
}
