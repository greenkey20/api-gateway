package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.application.ports.out.RouteProducer;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** 관리 API가 신호를 보내는 때 (실제 PostgreSQL): 저장이 커밋된 뒤에만, 자기 적재의 성패와 관계없이 보냄. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"gateway.admin.enabled=true", "gateway.route.source=database"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class RouteSignalTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    @LocalServerPort
    private int port;

    // 30초마다의 재적재가 끼어들지 않게 함. 이 컨텍스트는 다른 테스트가 도는 동안에도 남아 있어 그쪽 로그에도 섞임
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @Autowired
    private RouteUseCase routeUseCase;

    @MockitoBean
    private RouteProducer routeProducer;

    // 신호를 보낸 순간 다른 DB 연결에서 보이는 rule 행의 수
    private final List<String> visibleRows = new CopyOnWriteArrayList<>();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    @BeforeEach
    void reset() {
        sql("TRUNCATE tagw.apis; INSERT INTO tagw.apis (api_identification, api_name, http_method, request_path, service_name, cancel_yn)"
                + " VALUES ('API0000001', '채권 주문', 'ALL', '/app/bond-order/**', 'bond-order', 'N');");
        await().atMost(LIMIT).ignoreExceptions().until(() -> {
            routeUseCase.reload().block(LIMIT);
            return true;
        });
        when(routeProducer.pubRouteReload(any())).thenReturn(Mono.<Void>fromRunnable(() -> visibleRows.add(
                sql("SELECT count(*) FROM tagw.apis WHERE service_name = 'rule';"))).subscribeOn(Schedulers.boundedElastic()));
    }

    private static String sql(String sql) {
        return PostgresTestContainer.executeAsOwner(sql);
    }

    private WebTestClient.ResponseSpec register(String requestPath) {
        return WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).responseTimeout(LIMIT).build()
                .post().uri("/api/api/register").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .bodyValue(Map.of("api_identification", "API0000002", "api_name", "테스트", "http_method", "ALL",
                        "request_path", requestPath, "service_name", "rule"))
                .exchange();
    }

    @Test
    @DisplayName("신호를 보낼 때 저장한 행이 이미 커밋돼 있음")
    void 커밋_뒤_발행() {
        register("/app/rule/**").expectStatus().isOk();

        assertThat(visibleRows).containsExactly("1");
    }

    @Test
    @DisplayName("저장이 거절되면 신호를 보내지 않음")
    void 저장_실패면_발행_없음() {
        // 이미 등록된 라우트와 겹치는 api_identification
        sql("UPDATE tagw.apis SET api_identification = 'API0000002';");

        register("/app/rule/**").expectStatus().isBadRequest();

        assertThat(visibleRows).isEmpty();
    }

    @Test
    @DisplayName("자기 적재가 실패해 503·1008로 답해도 신호는 나감")
    void 적재_실패해도_발행() {
        sql("INSERT INTO tagw.apis (api_identification, api_name, http_method, request_path, service_name, cancel_yn)"
                + " VALUES ('X', '틀린 행', 'ALL', '/app/portfolio/**', 'portfolio', 'N');");

        register("/app/rule/**").expectStatus().isEqualTo(503).expectBody().jsonPath("$.content.errorCode").isEqualTo("1008");

        assertThat(visibleRows).containsExactly("1");
    }
}
