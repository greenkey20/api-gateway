package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.reactive.function.client.WebClient;

import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 기본 설정 130초를 실제 시간으로 재는 테스트: 129초에 온 응답은 200, 132초에 올 응답은 130초에 504·1006.
 * 2분 넘게 걸려 환경 변수 GATEWAY_REALTIME_TEST=true일 때만 실행함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "GATEWAY_REALTIME_TEST", matches = "true")
class RouteDeadlineRealTimeTest {

    private static MockDownstreamServer downstream;

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void route(DynamicPropertyRegistry registry) {
        downstream = MockDownstreamServer.start()
                .stub("/mock/129", Stub.status(200).body("ok-129".getBytes()).delay(Duration.ofSeconds(129)))
                .stub("/mock/132", Stub.status(200).body("ok-132".getBytes()).delay(Duration.ofSeconds(132)));
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "deadline-real-time-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
    }

    @AfterAll
    static void stopDownstream() {
        if (downstream != null) {
            downstream.stop();
        }
    }

    private record Result(String path, int status, String body, Duration elapsed) {
    }

    private Mono<Result> call(String path) {
        long started = System.nanoTime();
        return WebClient.create("http://localhost:" + port)
                .post().uri(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .bodyValue("order-1")
                .exchangeToMono(response -> response.bodyToMono(String.class).defaultIfEmpty("")
                        .map(body -> new Result(path, response.statusCode().value(), body,
                                Duration.ofNanos(System.nanoTime() - started))));
    }

    @Test
    @DisplayName("기본 설정(130초)에서 129초 응답은 200, 132초 응답은 130초에 504·1006이고 하위 서비스가 받은 요청은 1건씩")
    void 실제_130초() {
        List<Result> results = Flux.mergeSequential(call("/mock/129"), call("/mock/132"))
                .collectList()
                .block(Duration.ofSeconds(160));

        System.out.println("실제 시간 측정: " + results);
        assertThat(results).hasSize(2);
        assertThat(results.get(0).status()).isEqualTo(200);
        assertThat(results.get(0).body()).isEqualTo("ok-129");
        assertThat(results.get(1).status()).isEqualTo(504);
        assertThat(results.get(1).body()).contains("\"errorCode\":\"1006\"");
        assertThat(results.get(1).elapsed()).isBetween(Duration.ofMillis(129_900), Duration.ofMillis(131_900));
        assertThat(downstream.receivedCount()).isEqualTo(2);
    }
}
