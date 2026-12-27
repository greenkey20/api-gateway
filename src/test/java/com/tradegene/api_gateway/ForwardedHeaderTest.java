package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.commandservice.application.ports.out.CommonClient;
import com.tradegene.api_gateway.support.RawDownstreamServer;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 외부에서 보낸 X-Forwarded-*·HTTP_CLIENT_IP 헤더가 접속 IP·라우트·예약 경로 판정을 바꾸지 않는지 확인함.
 * Spring Boot는 쿠버네티스에서 forward-headers-strategy 기본값이 NATIVE가 되므로 쿠버네티스 환경으로 띄워 봄.
 * 관리 화면에서 framework 방식을 쓰게 되면(ADR-008) 이 테스트가 실패함 → 접속 IP를 얻는 방법과 함께 다시 정해야 함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.main.cloud-platform=kubernetes",
        "gateway.login.enabled=true"})
class ForwardedHeaderTest {

    private static final String FORGED_IP = "203.0.113.9";

    private static RawDownstreamServer downstream;

    @LocalServerPort
    private int port;

    @Autowired
    private CommonClient commonClient;

    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        downstream = RawDownstreamServer.start(socket -> RawDownstreamServer.respond(socket, 200, "application/json",
                List.of("Set-Cookie: test_token=" + TestJwtTokens.validToken()), "{\"status\":\"success\",\"content\":{}}"));
        registry.add("gateway.common.url", downstream::baseUrl);
        // 어떤 경로든 하위로 보내는 넓은 라우트 → 예약 경로 판정이 바뀌면 하위가 요청을 받게 됨
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "forwarded-header-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/**");
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    @BeforeEach
    void setUp() {
        downstream.clear();
        webTestClient = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .defaultHeader("X-Forwarded-For", FORGED_IP)
                .defaultHeader("HTTP_CLIENT_IP", FORGED_IP)
                .build();
    }

    @Test
    @DisplayName("위조한 X-Forwarded-For·HTTP_CLIENT_IP가 있어도 common에는 실제 접속 주소만 1개 감")
    void 접속_IP_위조_무시() {
        webTestClient.post().uri("/api/user/login")
                .bodyValue(Map.of("user_defined_field", "E1", "password", "test-only-password"))
                .exchange()
                .expectStatus().isOk();

        assertThat(downstream.receivedCount()).isEqualTo(1);
        assertThat(downstream.receivedRequests().get(0).headers().get("HTTP_CLIENT_IP")).containsExactly("127.0.0.1");
        assertThat(downstream.receivedRequests().get(0).headers().toString()).doesNotContain(FORGED_IP);
    }

    @Test
    @DisplayName("라우트로 들어온 X-Forwarded-For·HTTP_CLIENT_IP 위조 값은 하위로 가지 않음")
    void 라우트_접속_IP_위조_무시() {
        webTestClient.post().uri("/app/common/api/user/login")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange()
                .expectStatus().isOk();

        assertThat(downstream.receivedRequests()).hasSize(1);
        assertThat(downstream.receivedRequests().get(0).headers())
                .doesNotContainKey("X-Forwarded-For").doesNotContainKey("HTTP_CLIENT_IP");
    }

    @Test
    @DisplayName("접속 IP를 모르면 common에 HTTP_CLIENT_IP를 보내지 않음 (빈 값이나 null 문자열도 아님)")
    void 접속_IP_없으면_헤더_없음() {
        assertThat(commonClient.login("E1", "test-only-password", null).block(Duration.ofSeconds(10))).isNotNull();

        assertThat(downstream.receivedRequests()).hasSize(1);
        assertThat(downstream.receivedRequests().get(0).headers()).doesNotContainKey("HTTP_CLIENT_IP");
    }

    @Test
    @DisplayName("X-Forwarded-Prefix를 붙여도 하위로 가는 경로가 바뀌지 않음")
    void 라우트_경로_그대로() {
        webTestClient.get().uri("/app/x")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .header("X-Forwarded-Prefix", "/api")
                .exchange()
                .expectStatus().isOk();

        assertThat(downstream.receivedRequests()).hasSize(1);
        assertThat(downstream.receivedRequests().get(0).requestLine()).isEqualTo("GET /app/x HTTP/1.1");
    }

    @Test
    @DisplayName("예약 경로에 X-Forwarded-Prefix를 붙여도 404이고 하위 0건")
    void 예약_경로_그대로() {
        for (String prefix : List.of("/app", "/api", "/")) {
            webTestClient.get().uri("/api/x")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                    .header("X-Forwarded-Prefix", prefix)
                    .exchange()
                    .expectStatus().isNotFound()
                    .expectBody().jsonPath("$.content.errorCode").isEqualTo("1003");
        }

        assertThat(downstream.receivedCount()).isZero();
    }
}
