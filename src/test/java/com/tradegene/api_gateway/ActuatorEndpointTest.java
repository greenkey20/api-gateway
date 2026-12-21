package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 지표·헬스 경로 테스트: /metrics 아래 헬스·Prometheus만 열리고 나머지 관리 엔드포인트는 닫힘을 확인함.
 * 스프링 부트 테스트는 기본으로 지표 내보내기를 꺼서 Prometheus 엔드포인트가 생기지 않음
 * → 실제 기동과 같게 지표만 켬 (추적은 쓰지 않음).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@AutoConfigureObservability(tracing = false)
class ActuatorEndpointTest {

    private static final Duration PROMETHEUS_RESPONSE_TIMEOUT = Duration.ofSeconds(15);

    @Autowired
    private WebTestClient webTestClient;

    @ParameterizedTest(name = "{0} → 200 UP")
    @DisplayName("readiness·liveness는 200과 UP을 돌려줌")
    @ValueSource(strings = {
            "/metrics/health/readiness",
            "/metrics/health/liveness"
    })
    void 헬스_프로브(String path) {
        webTestClient.get().uri(path)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    @DisplayName("Prometheus 지표는 200이고 application 태그가 api-gateway임")
    void 프로메테우스_지표() {
        // 첫 scrape는 지표 등록·직렬화 준비로 느림 (전체 실행 중 첫 클래스일 때 5초 넘은 적 있음) → 이 요청만 응답 제한을 늘림
        String body = webTestClient.mutate().responseTimeout(PROMETHEUS_RESPONSE_TIMEOUT).build()
                .get().uri("/metrics/prometheus")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).contains("application=\"api-gateway\"");
    }

    @Test
    @DisplayName("헬스 응답에 구성 요소·상세 정보가 없음")
    void 헬스_상세_비공개() {
        webTestClient.get().uri("/metrics/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.components").doesNotExist()
                .jsonPath("$.details").doesNotExist();
    }

    @Test
    @DisplayName("/metrics 목록의 링크는 self·health·health-path·prometheus뿐임")
    void 엔드포인트_목록() throws Exception {
        String body = webTestClient.get().uri("/metrics")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        Set<String> linkKeys = new TreeSet<>();
        new ObjectMapper().readTree(body).path("_links").fieldNames().forEachRemaining(linkKeys::add);

        assertThat(linkKeys).containsExactlyInAnyOrder("self", "health", "health-path", "prometheus");
    }

    static Stream<Arguments> closedEndpoints() {
        return Stream.of(
                Arguments.of(HttpMethod.GET, "/metrics/env"),
                Arguments.of(HttpMethod.GET, "/metrics/beans"),
                Arguments.of(HttpMethod.GET, "/metrics/loggers"),
                Arguments.of(HttpMethod.GET, "/metrics/gateway/routes"),
                Arguments.of(HttpMethod.POST, "/metrics/restart"),
                Arguments.of(HttpMethod.POST, "/metrics/refresh"),
                Arguments.of(HttpMethod.POST, "/metrics/shutdown"),
                Arguments.of(HttpMethod.GET, "/actuator/health"));
    }

    @ParameterizedTest(name = "{0} {1} → 404")
    @DisplayName("노출하지 않은 관리 엔드포인트와 기본 /actuator 경로는 404임")
    @MethodSource("closedEndpoints")
    void 닫힌_엔드포인트(HttpMethod method, String path) {
        webTestClient.method(method).uri(path)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NOT_FOUND);
    }
}
