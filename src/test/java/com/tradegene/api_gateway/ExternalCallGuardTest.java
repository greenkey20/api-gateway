package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.LoopbackOnlyHttpClientConfiguration.LoopbackOnlyGuard;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 테스트 전용 외부 연결 차단기 자기 검증 (SKEL-009): loopback 밖 주소로 가는 라우트는 연결을 시작하기 전에 막히고
 * 게이트웨이는 공통 응답 형식의 5xx 오류를 바로 돌려주는지 확인함.
 * 192.0.2.1은 문서용 예약 주소(RFC 5737 TEST-NET-1)라 실제 서버가 없음. 연결을 시도했다면 연결 시간 제한까지 기다렸을 것이므로
 * 응답 시간도 함께 봄.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExternalCallGuardTest {

    // 연결을 시도하지 않았다면 바로 끝나야 함 (연결 시간 제한 기본값보다 충분히 짧게)
    private static final Duration RESPONSE_LIMIT = Duration.ofSeconds(5);

    // 응답 뒤에 늦게 채널이 만들어지는 경우까지 보려고 채널 수 0이 유지되는지 보는 시간
    private static final Duration CHANNEL_WATCH = Duration.ofMillis(200);

    @LocalServerPort
    private int port;

    @Autowired
    private LoopbackOnlyGuard loopbackOnlyGuard;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void outsideRoute(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "external-call-guard-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", () -> "http://192.0.2.1:9");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/outside/**");
    }

    @Test
    @DisplayName("loopback 밖 주소로 가는 라우트는 차단기가 1건 거절하고 5xx·공통 응답 형식 오류를 바로 돌려주며, 응답 뒤에도 loopback 밖 채널이 만들어지지 않음")
    void loopback_밖_연결_차단() throws Exception {
        WebTestClient webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();

        long started = System.nanoTime();
        // 전달 라우트에는 인증 필터가 걸리므로 유효한 테스트 토큰을 붙여 연결 단계까지 가게 함
        EntityExchangeResult<byte[]> result = webTestClient.get().uri(URI.create("http://localhost:" + port + "/outside/x"))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange()
                .expectBody()
                .returnResult();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(result.getStatus().is5xxServerError()).as("상태 %s", result.getStatus()).isTrue();
        JsonNode root = objectMapper.readTree(result.getResponseBodyContent());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isNotBlank();

        assertThat(loopbackOnlyGuard.rejectedCount()).isEqualTo(1);
        assertThat(loopbackOnlyGuard.rejectedHosts()).containsExactly("192.0.2.1");
        assertThat(elapsed).isLessThan(RESPONSE_LIMIT);
        // 테스트 스레드에서 짧게 되풀이해 확인함 (이벤트 루프에서 기다리지 않음)
        await().during(CHANNEL_WATCH).atMost(CHANNEL_WATCH.multipliedBy(5))
                .until(() -> loopbackOnlyGuard.nonLoopbackChannelCount() == 0);
    }
}
