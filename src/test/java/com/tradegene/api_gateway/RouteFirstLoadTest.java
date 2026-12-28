package com.tradegene.api_gateway;

import static com.tradegene.api_gateway.support.FakeApiReader.serviceRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.support.FakeApiReader;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.MockServiceAddressFilter;
import com.tradegene.api_gateway.support.TestJwtTokens;

import reactor.core.publisher.Flux;

/**
 * 기동할 때 DB를 읽지 못하는 경우 (ADR-002 U4): 앱은 뜨고, 첫 적재가 될 때까지 라우트 경로는 503·1008, 준비 상태는 DOWN.
 * DB와 행을 고치면 재시작 없이 켜짐.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"gateway.route.source=database",
        "gateway.route.load-timeout=300ms", "gateway.route.load-retry-interval=200ms", "gateway.login.enabled=true"})
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class RouteFirstLoadTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static final String PATH = "/app/bond-order/api/bond-order/detail";

    private static MockDownstreamServer downstream;

    @LocalServerPort
    private int port;

    // 30초마다의 재적재가 끼어들지 않게 함. 이 컨텍스트는 다른 테스트가 도는 동안에도 남아 있어 그쪽 로그에도 섞임
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @Autowired
    private FakeApiReader apiReader;

    @TestConfiguration
    static class Config {

        @Bean
        @Primary
        FakeApiReader fakeApiReader() {
            FakeApiReader reader = new FakeApiReader(List.of());
            reader.fails(new DataAccessResourceFailureException("test-db-down"));
            return reader;
        }

        @Bean
        MockServiceAddressFilter mockServiceAddressFilter() {
            return new MockServiceAddressFilter().service("bond-order", downstream.port());
        }
    }

    @DynamicPropertySource
    static void downstream(DynamicPropertyRegistry registry) {
        downstream = MockDownstreamServer.start()
                .stub("/api/bond-order/detail", Stub.status(200))
                .stub("/api/user/login", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .header(HttpHeaders.SET_COOKIE, "test_token=" + TestJwtTokens.validToken() + "; Path=/; HttpOnly")
                        .body("{\"status\":\"success\",\"content\":{}}".getBytes(StandardCharsets.UTF_8)));
        registry.add("gateway.common.url", downstream::baseUrl);
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    private WebTestClient client() {
        return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(LIMIT).build();
    }

    private void assertNotLoaded() {
        client().get().uri("/metrics/health/readiness").exchange()
                .expectStatus().isEqualTo(503).expectBody().jsonPath("$.status").isEqualTo("DOWN");
        client().get().uri("/metrics/health/liveness").exchange().expectStatus().isOk();
        client().get().uri(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .header(HttpHeaders.ORIGIN, "http://screen.example")
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().exists("trace_id")
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://screen.example")
                .expectBody().jsonPath("$.content.errorCode").isEqualTo("1008");
    }

    @Test
    @DisplayName("DB 오류 → 응답 없는 DB → 잘못된 행: 모두 503·1008과 준비 상태 DOWN, 로그인은 됨. 행을 고치면 재시작 없이 전달되고 준비 상태 UP")
    void 첫_적재_실패와_복구(CapturedOutput output) {
        assertNotLoaded();
        client().get().uri("/no-such-path").exchange().expectStatus().isNotFound();
        assertThat(downstream.receivedCount()).isZero();
        client().post().uri("/api/user/login")
                .bodyValue(Map.of("user_defined_field", TestJwtTokens.EMPLOYEE_NUMBER, "password", "test-only-password"))
                .exchange().expectStatus().isOk();
        await().atMost(LIMIT).untilAsserted(() -> {
            assertThat(output.getAll()).contains("uri=" + PATH + " route=- status=503 ", "errorCode=1008");
            assertThat(output.getAll().split("test-db-down", -1)).as("다시 시도함").hasSizeGreaterThan(2);
        });

        apiReader.answers(Flux::never);
        await().atMost(LIMIT).untilAsserted(() -> assertThat(output.getAll()).contains("DB 오류=java.util.concurrent.TimeoutException"));
        assertNotLoaded();

        apiReader.returns(List.of(serviceRow(1, "bond-order"), serviceRow(2, "BAD")));
        await().atMost(LIMIT).untilAsserted(() -> assertThat(output.getAll()).contains("id=2 service_name"));
        assertNotLoaded();

        apiReader.returns(List.of(serviceRow(1, "bond-order")));
        await().atMost(LIMIT).untilAsserted(() -> client().get().uri("/metrics/health/readiness").exchange().expectStatus().isOk());
        client().get().uri(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange().expectStatus().isOk();
        client().get().uri("/app/no-such-service/x").exchange().expectStatus().isNotFound();
        assertThat(output.getAll()).contains("라우트 적재 완료 count=1");
    }
}
