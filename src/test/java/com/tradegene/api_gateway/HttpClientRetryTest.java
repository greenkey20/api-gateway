package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.CloseBeforeSendCustomizer;
import com.tradegene.api_gateway.support.CloseBeforeSendCustomizer.Cut;
import com.tradegene.api_gateway.support.RawDownstreamServer;
import com.tradegene.api_gateway.support.RawDownstreamServer.Script;
import com.tradegene.api_gateway.support.TestJwtTokens;

import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

/**
 * 자동 재전송 방지 테스트. 라우트용 HttpClient와 common용 WebClient에 각각 같은 상황을 만들어 클라이언트 시도 횟수와 서버 수신 횟수를 따로 셈.
 * - 보내기 전 끊김: 요청 헤더를 보내기 직전에 연결을 끊음. 새 연결·재사용 연결
 *   - 채널을 닫기만 하면(CLOSE) reactor-netty 1.2.18이 기본 설정에서도 다시 보내지 않음
 *   - "Connection reset by peer" 오류 신호가 오면(RESET_BY_PEER) 기본 설정은 다시 보내고, disableRetry(true)는 보내지 않음
 * - 받은 뒤 끊김: 서버가 본문까지 읽고 응답 없이 끊음 (정상 종료·RST). 설정과 관계없이 다시 보내지 않아야 함
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "gateway.login.enabled=true")
class HttpClientRetryTest {

    private static final Script LOGIN_OK = socket -> RawDownstreamServer.respond(socket, 200, "application/json",
            List.of("Set-Cookie: test_token=" + TestJwtTokens.validToken()), "{\"status\":\"success\",\"content\":{}}");

    private static RawDownstreamServer downstream;

    private static RawDownstreamServer common;

    @LocalServerPort
    private int port;

    @Autowired
    private CloseBeforeSendCustomizer attempts;

    private final ObjectMapper objectMapper = new ObjectMapper();

    // 라우트용·common용 클라이언트 둘 다에 붙음 → 시도 횟수를 같은 자리에서 셈 (테스트마다 한쪽만 부름)
    @TestConfiguration
    static class CustomizerConfig {

        @Bean
        CloseBeforeSendCustomizer closeBeforeSendCustomizer() {
            return new CloseBeforeSendCustomizer();
        }
    }

    @DynamicPropertySource
    static void route(DynamicPropertyRegistry registry) {
        downstream = RawDownstreamServer.start(RawDownstreamServer.RESPOND_OK);
        common = RawDownstreamServer.start(LOGIN_OK);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "retry-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
        registry.add("gateway.common.url", common::baseUrl);
    }

    @AfterAll
    static void stopServers() {
        downstream.stop();
        common.stop();
    }

    @BeforeEach
    void clear() {
        attempts.clear();
    }

    /** 게이트웨이의 두 클라이언트. */
    private enum Client {

        ROUTE(RawDownstreamServer.RESPOND_OK, 500, "9999"),
        COMMON(LOGIN_OK, 503, "1005");

        private final Script ok;

        // 연결이 끊겼을 때 게이트웨이 응답
        private final int failureStatus;

        private final String failureCode;

        Client(Script ok, int failureStatus, String failureCode) {
            this.ok = ok;
            this.failureStatus = failureStatus;
            this.failureCode = failureCode;
        }

        private RawDownstreamServer server() {
            return this == ROUTE ? downstream : common;
        }
    }

    private EntityExchangeResult<byte[]> call(Client client) {
        WebTestClient webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(20)).build();
        return (client == Client.ROUTE
                ? webTestClient.post().uri("/mock/order")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                        .bodyValue("order-1")
                : webTestClient.post().uri("/api/user/login")
                        .bodyValue(Map.of("user_defined_field", "E1", "password", "test-only-password")))
                .exchange()
                .expectBody()
                .returnResult();
    }

    /** 풀에 남은 연결을 없앰: 받은 뒤 끊는 요청을 1번 보냄. */
    private void dropPooledConnection(Client client) {
        client.server().script(RawDownstreamServer.CLOSE);
        call(client);
        client.server().script(client.ok);
    }

    private void assertFailedOnce(Client client, int receivedCount) throws Exception {
        EntityExchangeResult<byte[]> result = call(client);

        System.out.println("재전송 관찰(설정 후): client=" + client + " 시도=" + attempts.attemptCount() + " 수신="
                + client.server().receivedCount() + " 연결=" + client.server().connectionCount() + " 상태=" + result.getStatus());
        assertThat(attempts.attemptCount()).as("클라이언트 시도 횟수").isEqualTo(1);
        assertThat(client.server().receivedCount()).as("서버 수신 횟수").isEqualTo(receivedCount);
        assertThat(result.getStatus().value()).isEqualTo(client.failureStatus);
        assertThat(objectMapper.readTree(result.getResponseBodyContent()).path("content").path("errorCode").asText())
                .isEqualTo(client.failureCode);
    }

    static Stream<Arguments> clientsAndCuts() {
        return Stream.of(Client.values()).flatMap(client -> Stream.of(Cut.values()).map(cut -> Arguments.of(client, cut)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("보내기 전 끊김(새 연결): 시도 1번, 수신 0건, 다시 보내지 않음")
    @MethodSource("clientsAndCuts")
    void 보내기_전_끊김_새_연결(Client client, Cut cut) throws Exception {
        dropPooledConnection(client);
        client.server().clear();
        attempts.clear();
        attempts.cutNextAttempt(cut);

        assertFailedOnce(client, 0);

        // 서버가 연결을 받아들이는 스레드는 따로 돌므로 잠깐 기다림
        await().atMost(Duration.ofSeconds(3)).untilAsserted(
                () -> assertThat(client.server().connectionCount()).as("새 연결").isEqualTo(1));
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("보내기 전 끊김(재사용 연결): 시도 1번, 수신 0건, 다시 보내지 않음")
    @MethodSource("clientsAndCuts")
    void 보내기_전_끊김_재사용_연결(Client client, Cut cut) throws Exception {
        client.server().script(client.ok);
        assertThat(call(client).getStatus().value()).isEqualTo(200);
        client.server().clear();
        attempts.clear();
        attempts.cutNextAttempt(cut);

        assertFailedOnce(client, 0);

        assertThat(client.server().connectionCount()).as("재사용 연결이므로 새 연결 없음").isZero();
    }

    static Stream<Arguments> clientsAndCloses() {
        return Stream.of(Client.values()).flatMap(client -> Stream.of(
                Arguments.of(client, "정상 종료", RawDownstreamServer.CLOSE),
                Arguments.of(client, "RST", RawDownstreamServer.RESET)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("받은 뒤 끊김: 시도 1번, 수신 1건. 라우트는 500·9999 (503이 아님), 로그인은 503·1005")
    @MethodSource("clientsAndCloses")
    void 받은_뒤_끊김(Client client, String name, Script script) throws Exception {
        client.server().script(script);
        client.server().clear();
        attempts.clear();

        assertFailedOnce(client, 1);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("대조: reactor-netty 기본 설정은 채널을 닫기만 하면 다시 보내지 않고, Connection reset by peer 신호에는 한 번 다시 보냄")
    @EnumSource(Cut.class)
    void 기본_설정의_재전송(Cut cut) {
        CloseBeforeSendCustomizer plainAttempts = new CloseBeforeSendCustomizer();
        HttpClient plain = plainAttempts.customize(HttpClient.create(ConnectionProvider.newConnection()));
        downstream.script(RawDownstreamServer.RESPOND_OK);
        downstream.clear();
        plainAttempts.cutNextAttempt(cut);

        Integer status = plain.post().uri(downstream.baseUrl() + "/order")
                .send((request, outbound) -> outbound.sendString(Mono.just("order-1")))
                .response()
                .map(response -> response.status().code())
                .onErrorReturn(-1)
                .block(Duration.ofSeconds(20));

        boolean retried = cut == Cut.RESET_BY_PEER;
        assertThat(plainAttempts.attemptCount()).isEqualTo(retried ? 2 : 1);
        assertThat(downstream.receivedCount()).isEqualTo(retried ? 1 : 0);
        assertThat(status).isEqualTo(retried ? 200 : -1);
    }
}
