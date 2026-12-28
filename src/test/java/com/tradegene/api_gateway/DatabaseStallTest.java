package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.MockServiceAddressFilter;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 풀에 연결이 없을 때 DB가 접속만 받고 답하지 않는 경우 (실제 PostgreSQL): 다시 적재할 때마다 새로 접속해도 연결이 최대 연결 수를 넘지 않음.
 * 연결 수는 리눅스의 소켓 목록에서 셈 (멈춘 DB에는 물을 수 없고, 풀은 버린 접속을 세지 않음).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"gateway.route.source=database",
        "gateway.admin.enabled=true", "gateway.database.pool.max-size=5", "gateway.database.pool.max-acquire-time=2s",
        "gateway.database.connect-timeout=1s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class DatabaseStallTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    private static final int MAX_CONNECTIONS = 5;

    // /proc/net/tcp의 상태 값
    private static final String ESTABLISHED = "01";

    // /proc/net/tcp의 타이머 종류 가운데 keepalive (보낸 것이 모두 확인된 연결에서)
    private static final String KEEPALIVE_TIMER = "02:";

    private static MockDownstreamServer downstream;

    // 부르는 때를 테스트가 정함
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @LocalServerPort
    private int port;

    @Autowired
    private RouteUseCase routeUseCase;

    @TestConfiguration
    static class Config {

        @Bean
        MockServiceAddressFilter mockServiceAddressFilter() {
            return new MockServiceAddressFilter().service("bond-order", downstream.port());
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis; INSERT INTO tagw.apis (api_identification, api_name, http_method,"
                + " request_path, service_name, cancel_yn) VALUES ('API0000001', '테스트', 'ALL', '/app/bond-order/**', 'bond-order', 'N');");
        downstream = MockDownstreamServer.start().stub("/api/x", Stub.status(200));
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    /** DB로 맺은 연결마다 타이머 칸 하나 */
    private static List<String> connections() {
        String databasePort = ":%04X".formatted(URI.create(PostgresTestContainer.url().substring("jdbc:".length())).getPort());
        try {
            // Java는 127.0.0.1로 맺은 연결도 IPv6 소켓으로 만들 수 있어 두 목록을 함께 봄
            List<String> sockets = new ArrayList<>(Files.readAllLines(Path.of("/proc/self/net/tcp")));
            sockets.addAll(Files.readAllLines(Path.of("/proc/self/net/tcp6")));
            return sockets.stream()
                    .map(line -> line.trim().split("\\s+"))
                    .filter(fields -> fields[2].endsWith(databasePort) && fields[3].equals(ESTABLISHED))
                    .map(fields -> fields[5])
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException("소켓 목록을 읽지 못함", e);
        }
    }

    private WebTestClient client() {
        return WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).responseTimeout(LIMIT)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken()).build();
    }

    private void awaitReload() {
        await().atMost(LIMIT).untilAsserted(() -> assertThatCode(() -> routeUseCase.reload().block(LIMIT)).doesNotThrowAnyException());
    }

    @Test
    @DisplayName("답 없는 DB에 재적재를 8번 되풀이해도 연결은 5개까지이고, 그동안 전달과 준비 상태는 그대로이며 관리 API는 9999로 끝남. DB가 풀리면 다시 적재됨")
    void 연결이_쌓이지_않음() {
        awaitReload();
        // 앞 테스트가 남긴 연결까지 모두 끊어 0에서 시작함
        PostgresTestContainer.executeAsOwner("SELECT count(pg_terminate_backend(pid)) FROM pg_stat_activity"
                + " WHERE backend_type = 'client backend' AND pid <> pg_backend_pid();");
        await().atMost(LIMIT).until(() -> connections().isEmpty());

        PostgresTestContainer.pause();
        try {
            for (int i = 0; i < 8; i++) {
                long started = System.nanoTime();
                assertThat(catchThrowable(() -> routeUseCase.reload().block(LIMIT))).hasStackTraceContaining("Connection acquisition timed out");
                assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
            }
            assertThat(connections()).hasSizeBetween(1, MAX_CONNECTIONS);

            client().get().uri("/app/bond-order/api/x").exchange().expectStatus().isOk();
            client().get().uri("/metrics/health/readiness").exchange().expectStatus().isOk();
            long started = System.nanoTime();
            client().post().uri("/api/api/cancel").bodyValue(Map.of("api_id", 1)).exchange()
                    .expectStatus().isEqualTo(500).expectBody().jsonPath("$.content.errorCode").isEqualTo("9999");
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
        } finally {
            PostgresTestContainer.resume();
        }

        awaitReload();
        assertThat(connections()).hasSizeBetween(1, MAX_CONNECTIONS);
        // 상대가 사라진 연결을 운영체제가 찾아 끊게 하는 keepalive가 켜져 있음
        assertThat(connections()).allMatch(timer -> timer.startsWith(KEEPALIVE_TIMER));
    }
}
