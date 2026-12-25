package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ServerWebExchange;

import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;

import reactor.blockhound.BlockingOperationError;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

/**
 * BlockHound 검출 테스트: 테스트 JVM에 BlockHound가 설치되어(blockhound-junit-platform) 이벤트 루프·non-blocking 스레드의
 * 블로킹 호출이 오류(BlockingOperationError)가 되는지 확인함. BlockHound가 설치되지 않으면 이 테스트가 실패함.
 * 일부러 블로킹하는 GlobalFilter는 이 테스트 컨텍스트에만 있고, 경로 /blocking-probe/**에서만 동작함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BlockHoundDetectionTest {

    private static final String PROBE_PATH = "/blocking-probe/x";

    private static MockDownstreamServer mockDownstream;

    @LocalServerPort
    private int port;

    @Autowired
    private BlockingProbeFilter blockingProbeFilter;

    @DynamicPropertySource
    static void probeRoute(DynamicPropertyRegistry registry) {
        mockDownstream = MockDownstreamServer.start()
                .stub(PROBE_PATH, Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body("{}".getBytes(StandardCharsets.UTF_8)));

        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "blockhound-probe");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", mockDownstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/blocking-probe/**");
    }

    @AfterAll
    static void stopMockDownstream() {
        if (mockDownstream != null) {
            mockDownstream.stop();
        }
    }

    /**
     * 요청을 처리하는 스레드에서 Thread.sleep을 불러 보고, 검출된 오류와 스레드 이름을 기록하는 테스트 전용 필터.
     * 다른 GlobalFilter가 스레드를 바꾸기 전에 확인하려고 예약 경로 필터(HIGHEST_PRECEDENCE) 바로 뒤로 순서를 정함.
     */
    static final class BlockingProbeFilter implements GlobalFilter, Ordered {

        private final Queue<Throwable> detected = new ConcurrentLinkedQueue<>();

        private final Queue<String> threadNames = new ConcurrentLinkedQueue<>();

        @Override
        public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
            if (!exchange.getRequest().getPath().value().startsWith("/blocking-probe/")) {
                return chain.filter(exchange);
            }
            threadNames.add(Thread.currentThread().getName());
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Mono.error(e);
            } catch (BlockingOperationError e) {
                detected.add(e);
                return Mono.error(e);
            }
            return chain.filter(exchange);
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE + 1;
        }
    }

    @TestConfiguration
    static class ProbeFilterConfig {

        @Bean
        BlockingProbeFilter blockingProbeFilter() {
            return new BlockingProbeFilter();
        }
    }

    private static Mono<Integer> sleepThenOne() {
        return Mono.fromCallable(() -> {
            Thread.sleep(1);
            return 1;
        });
    }

    @Test
    @DisplayName("Schedulers.parallel()에서 Thread.sleep을 부르면 BlockingOperationError")
    void parallel_스케줄러_sleep_검출() {
        StepVerifier.create(sleepThenOne().subscribeOn(Schedulers.parallel()))
                .expectError(BlockingOperationError.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("boundedElastic()으로 격리한 Thread.sleep은 검출되지 않음")
    void boundedElastic_격리_sleep_통과() {
        StepVerifier.create(sleepThenOne().subscribeOn(Schedulers.boundedElastic()))
                .expectNext(1)
                .expectComplete()
                .verify(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("게이트웨이 필터가 서버 이벤트 루프(webflux-http-nio-… 또는 -epoll-…)에서 Thread.sleep을 부르면 검출되고 요청은 5xx")
    void 이벤트_루프_필터_sleep_검출() {
        WebTestClient webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();

        webTestClient.get().uri(URI.create("http://localhost:" + port + PROBE_PATH))
                .exchange()
                .expectStatus().is5xxServerError();

        assertThat(blockingProbeFilter.threadNames).hasSize(1);
        // 게이트웨이 서버의 이벤트 루프 스레드 이름 = webflux-http-nio-N, 리눅스에서 epoll을 쓰면 webflux-http-epoll-N (Spring Boot 내장 Netty 서버).
        // 하위 호출 클라이언트(HttpClient)의 이벤트 루프는 이름이 reactor-http-로 시작함
        assertThat(blockingProbeFilter.threadNames.peek()).matches("webflux-http-(nio|epoll)-\\d+");
        assertThat(blockingProbeFilter.detected).hasSize(1);
        assertThat(blockingProbeFilter.detected.peek()).isInstanceOf(BlockingOperationError.class)
                .hasMessageContaining("java.lang.Thread.sleep");
        // 블로킹이 검출되어 하위 서비스로 넘어가지 않음
        assertThat(mockDownstream.receivedCount()).isZero();
    }
}
