package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;

/**
 * 트랜잭션이 열린 뒤(표 잠금을 기다리는 동안) 관리 API의 제한 시간이 지나는 경우 (실제 PostgreSQL).
 * SQL 제한 시간을 더 길게 두어 관리 API의 제한 시간이 먼저 끊게 함 (반대 경우 = ApiControllerTimeoutTest).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"gateway.admin.enabled=true",
        "gateway.route.source=properties", "gateway.admin.timeout=8s", "gateway.database.statement-timeout=60s",
        "gateway.database.pool.max-size=5",
        // 첫 연결은 클래스를 읽는 시간까지 더해져, 느린 디스크에서는 10초를 넘기도 함
        "gateway.database.pool.max-acquire-time=40s", "gateway.database.connect-timeout=20s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class ApiControllerLockTimeoutTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);

    @LocalServerPort
    private int port;

    @Autowired
    private ConnectionPool connectionPool;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    private static String sql(String sql) {
        return PostgresTestContainer.executeAsOwner(sql);
    }

    private CompletableFuture<HttpResponse<String>> register() {
        String body = """
                {"api_identification":"API0000001","api_name":"테스트","http_method":"ALL",\
                "request_path":"/app/bond-order/**","service_name":"bond-order"}""";
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/api/register"))
                .header("Authorization", "Bearer " + TestJwtTokens.validToken()).header("Content-Type", "application/json")
                .timeout(LIMIT).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("잠금을 기다리던 등록이 제한 시간(8초)에 끊기면 500·9999. 앞의 잠금을 풀어도 저장되지 않고 잠금과 연결이 남지 않으며, 다시 등록하면 200")
    void 잠금을_기다리다_시간을_넘김() throws Exception {
        sql("TRUNCATE tagw.apis;");
        // 연결을 미리 맺어 둠 → 재는 시간에 첫 연결 시간이 섞이지 않게 함
        await().atMost(LIMIT).untilAsserted(() -> assertThat(register().get(60, TimeUnit.SECONDS).statusCode()).isEqualTo(200));
        sql("TRUNCATE tagw.apis;");

        Connection connection = connectionPool.create().block(LIMIT);
        try {
            Mono.from(connection.beginTransaction()).block(LIMIT);
            Mono.from(connection.createStatement("LOCK TABLE tagw.apis IN SHARE ROW EXCLUSIVE MODE").execute())
                    .flatMap(result -> Mono.from(result.getRowsUpdated())).block(LIMIT);

            long start = System.nanoTime();
            CompletableFuture<HttpResponse<String>> request = register();
            // 트랜잭션을 연 채 LOCK 문장에서 기다리는 중임을 DB에서 확인함
            await().atMost(Duration.ofSeconds(7)).untilAsserted(() -> assertThat(sql("SELECT count(*) FROM pg_stat_activity"
                    + " WHERE wait_event_type = 'Lock' AND xact_start IS NOT NULL AND query LIKE 'LOCK TABLE tagw.apis%';")).isEqualTo("1"));
            assertThat(request).isNotDone();

            HttpResponse<String> response = request.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(500);
            assertThat(response.body()).contains("\"errorCode\":\"9999\"");
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofSeconds(7), Duration.ofSeconds(16));
        } finally {
            Mono.from(connection.rollbackTransaction()).then(Mono.from(connection.close())).block(LIMIT);
        }

        // SQL 제한 시간(60초)이 끊어 준 것이 아님을 보이려고 그보다 짧게 기다림
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(connectionPool.getMetrics().orElseThrow().acquiredSize()).isZero();
            assertThat(sql("SELECT count(*) FROM pg_locks WHERE relation = 'tagw.apis'::regclass"
                    + " AND mode = 'ShareRowExclusiveLock';")).isEqualTo("0");
        });
        assertThat(sql("SELECT count(*) FROM tagw.apis;")).isEqualTo("0");
        assertThat(register().get(LIMIT.toSeconds(), TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(sql("SELECT count(*) FROM tagw.apis;")).isEqualTo("1");
    }
}
