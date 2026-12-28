package com.tradegene.api_gateway;

import static com.tradegene.api_gateway.support.FakeApiReader.row;
import static com.tradegene.api_gateway.support.FakeApiReader.serviceRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.support.FakeApiReader;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.MockServiceAddressFilter;
import com.tradegene.api_gateway.support.TestJwtTokens;

/** gateway.route.source=compare: 요청은 늘 설정 파일의 라우트로 처리하고, DB 목록과 다른 점은 로그에만 남김. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "gateway.route.source=compare")
@ExtendWith(OutputCaptureExtension.class)
class RouteCompareTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static final List<Api> SAME = List.of(serviceRow(2, "rule"), serviceRow(1, "bond-order"));

    private static MockDownstreamServer downstream;

    @LocalServerPort
    private int port;

    // 30초마다의 재적재가 끼어들지 않게 함. 이 컨텍스트는 다른 테스트가 도는 동안에도 남아 있어 그쪽 로그에도 섞임
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @Autowired
    private RouteUseCase routeUseCase;

    @Autowired
    private FakeApiReader apiReader;

    @TestConfiguration
    static class Config {

        @Bean
        @Primary
        FakeApiReader fakeApiReader() {
            return new FakeApiReader(SAME);
        }

        @Bean
        MockServiceAddressFilter mockServiceAddressFilter() {
            return new MockServiceAddressFilter().service("bond-order", downstream.port());
        }
    }

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        downstream = MockDownstreamServer.start().stub("/api/x", Stub.status(200));
        List<String> services = List.of("bond-order", "rule");
        for (int i = 0; i < services.size(); i++) {
            String service = services.get(i);
            String prefix = "spring.cloud.gateway.server.webflux.routes[" + i + "].";
            registry.add(prefix + "id", () -> service);
            registry.add(prefix + "predicates[0]", () -> "Path=/app/" + service + "/**");
            registry.add(prefix + "filters[0]", () -> "StripPrefix=2");
            registry.add(prefix + "uri", () -> "http://" + service + ":8000");
        }
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    @AfterEach
    void 설정_파일의_라우트로_처리함() {
        WebTestClient client = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(LIMIT).build();
        client.get().uri("/app/bond-order/api/x").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange().expectStatus().isOk();
        client.get().uri("/app/db-only/api/x").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange().expectStatus().isNotFound();
        client.get().uri("/metrics/health/readiness").exchange().expectStatus().isOk();
    }

    @Test
    @DisplayName("같으면 개수와 함께 같다고 남김 (순서는 보지 않음)")
    void 같음(CapturedOutput output) {
        routeUseCase.reload().block(LIMIT);

        assertThat(output.getAll()).contains("라우트 비교 완료 count=2");
    }

    @Test
    @DisplayName("한쪽에만 있는 라우트를 이름으로 남김")
    void 다름(CapturedOutput output) {
        apiReader.returns(List.of(row(1, "GET", "/app/bond-order/api/x", "bond-order"), serviceRow(3, "db-only"), serviceRow(2, "rule")));
        assertThatThrownBy(() -> routeUseCase.reload().block(LIMIT)).isInstanceOf(DomainException.class);

        assertThat(output.getAll()).contains("설정 파일의 라우트와 다름 3건: bond-order(설정 파일에만 있음), "
                + "bond-order.API0000001(DB에만 있음), db-only(DB에만 있음)");
    }

    @Test
    @DisplayName("DB 오류여도 요청 처리와 준비 상태는 그대로임")
    void DB_오류(CapturedOutput output) {
        apiReader.fails(new DataAccessResourceFailureException("test-db-down"));
        assertThatThrownBy(() -> routeUseCase.reload().block(LIMIT)).isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(output.getAll()).contains("라우트 비교 실패, 설정 파일의 라우트로 처리 중", "test-db-down");
    }
}
