package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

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
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.MockServiceAddressFilter;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;
import com.tradegene.api_gateway.web.RequestAttributes;

import io.micrometer.core.instrument.MeterRegistry;

/** 실제 PostgreSQL의 tagw.apis로 라우트를 만듦: 저장 → 다시 적재 → 전달, 취소 → 다시 적재 → 404, 응답 없는 DB. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"gateway.route.source=database",
        "gateway.route.load-retry-interval=200ms", "gateway.route.load-timeout=2s",
        // 업무 PC에서는 첫 연결이 3초를 넘기도 함
        "gateway.database.pool.max-acquire-time=20s", "gateway.database.connect-timeout=10s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class RouteFromDatabaseTest {

    private static final Duration LIMIT = Duration.ofSeconds(20);

    private static MockDownstreamServer downstream;

    @LocalServerPort
    private int port;

    // 30초마다의 재적재가 끼어들지 않게 함. 이 컨텍스트는 다른 테스트가 도는 동안에도 남아 있어 그쪽 로그에도 섞임
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @Autowired
    private ApiStore apiStore;

    @Autowired
    private ApiReader apiReader;

    @Autowired
    private RouteUseCase routeUseCase;

    @Autowired
    private MeterRegistry meterRegistry;

    @TestConfiguration
    static class Config {

        @Bean
        MockServiceAddressFilter mockServiceAddressFilter() {
            return new MockServiceAddressFilter().service("bond-order", downstream.port()).service("rule", downstream.port());
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis;");
        downstream = MockDownstreamServer.start().stub("/api/x", Stub.status(200));
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    private Api save(String identification, String serviceName) {
        Api api = new Api();
        api.setApiIdentification(identification);
        api.setApiName("테스트");
        api.setHttpMethod("ALL");
        api.setRequestPath("/app/" + serviceName + "/**");
        api.setServiceName(serviceName);
        api.setCancelYn("N");
        return save(api);
    }

    private Api save(Api api) {
        return apiStore.save(api)
                .contextWrite(context -> context.put(RequestAttributes.EMPLOYEE_NUMBER, "E10001")).block(LIMIT);
    }

    private int status(String path) {
        return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(LIMIT).build()
                .get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange().expectBody().returnResult().getStatus().value();
    }

    @Test
    @DisplayName("빈 표에서는 503이고, 행을 넣으면 첫 적재가 됨. 등록과 취소는 다시 적재하면 바로 반영되고, DB가 멎어도 이전 목록으로 전달함")
    void 저장하고_다시_적재() throws IOException {
        assertThat(status("/app/bond-order/api/x")).isEqualTo(503);
        save("API0000001", "bond-order");
        await().atMost(LIMIT).untilAsserted(() -> assertThat(status("/app/bond-order/api/x")).isEqualTo(200));

        assertThat(status("/app/rule/api/x")).isEqualTo(404);
        Api rule = save("API0000002", "rule");
        routeUseCase.reload().block(LIMIT);
        assertThat(status("/app/rule/api/x")).isEqualTo(200);

        Api cancelled = apiReader.findByApiId(rule.getApiId()).block(LIMIT);
        cancelled.setCancelYn("Y");
        save(cancelled);
        routeUseCase.reload().block(LIMIT);
        assertThat(status("/app/rule/api/x")).isEqualTo(404);
        assertThat(status("/app/bond-order/api/x")).isEqualTo(200);

        // 풀의 최대 연결 수(5)보다 많이 시간을 넘겨도 DB가 풀리면 다시 적재됨
        PostgresTestContainer.pause();
        try {
            for (int i = 0; i < 7; i++) {
                assertThat(catchThrowable(() -> routeUseCase.reload().block(LIMIT))).isNotNull();
            }
            assertThat(status("/app/bond-order/api/x")).isEqualTo(200);
        } finally {
            PostgresTestContainer.resume();
        }
        await().atMost(LIMIT).untilAsserted(() -> assertThatCode(() -> routeUseCase.reload().block(LIMIT)).doesNotThrowAnyException());
        save("API0000003", "rule");
        routeUseCase.reload().block(LIMIT);
        assertThat(status("/app/rule/api/x")).isEqualTo(200);

        // 개발 DB에 넣을 30행 초안이 실행되고 적재 규칙에 맞음
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis;");
        PostgresTestContainer.executeAsOwner(Files.readString(Path.of("docs/proposals/api_gateway_route_rows_draft.sql"))
                .replace("-- COMMIT;", "COMMIT;"));
        routeUseCase.reload().block(LIMIT);
        assertThat(meterRegistry.get("spring.cloud.gateway.routes.count").gauge().value()).isEqualTo(30);
        assertThat(status("/app/bond-order/api/x")).isEqualTo(200);
    }
}
