package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.TestJwtTokens;

import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerResponse;

/**
 * CORS 테스트: 허용한 화면 주소만 받는지(ADR-038), 하위 서비스가 붙인 CORS 헤더와 겹치지 않는지 확인함.
 * 하위 서비스는 테스트 안에서 띄운 목 서버(reactor-netty, 임의 포트)로 대신함 → 밖으로 나가는 통신 없음.
 * @AutoConfigureWebTestClient의 클라이언트는 애플리케이션 컨텍스트에 직접 붙는 모의 요청(호스트 없는 상대 URI)이라
 * CORS 처리기가 origin 비교를 못 하고 거절함 → 실제 포트에 HTTP로 붙는 클라이언트를 씀.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CorsTest {

    private static final String ORIGIN = "http://screen.example";

    // 하위 서비스가 게이트웨이와 다른 CORS 값을 보내도 게이트웨이 값이 남는지 보려고 일부러 다르게 둠
    private static final String DOWNSTREAM_ORIGIN = "http://downstream.example";

    private static final AtomicInteger DOWNSTREAM_CALLS = new AtomicInteger();

    private static DisposableServer mockDownstream;

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    @BeforeEach
    void bindToServer() {
        webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @DynamicPropertySource
    static void mockRoute(DynamicPropertyRegistry registry) {
        // 하위 서비스 흉내: 게이트웨이와 다른 값의 자체 CORS 헤더(Allow-Origin·Allow-Credentials·Vary)를 붙여 응답함
        mockDownstream = HttpServer.create()
                .host("127.0.0.1")
                .port(0)
                .route(routes -> routes.route(request -> request.uri().startsWith("/mock/"), (request, response) -> _counted(response)
                        .header(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, DOWNSTREAM_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "false")
                        .header(HttpHeaders.VARY, "Origin")
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .sendString(Mono.just("{\"status\":\"success\",\"content\":{}}"))))
                .bindNow();

        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "cors-test-mock");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri",
                () -> "http://127.0.0.1:" + mockDownstream.port());
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
    }

    private static HttpServerResponse _counted(HttpServerResponse response) {
        DOWNSTREAM_CALLS.incrementAndGet();
        return response;
    }

    @TestConfiguration
    static class ErrorRoutes {

        @Bean
        RouterFunction<ServerResponse> corsErrorTestRoutes() {
            return route(RequestPredicates.GET("/test-error/forbidden"),
                    request -> Mono.error(new DomainException(ErrorInfo.ERROR_1002)))
                    .andRoute(RequestPredicates.GET("/test-error/runtime"),
                            request -> Mono.error(new RuntimeException("cors-test-runtime")));
        }
    }

    @AfterAll
    static void stopMockDownstream() {
        if (mockDownstream != null) {
            mockDownstream.disposeNow();
        }
    }

    @Test
    @DisplayName("사전 요청(GET·user_id 헤더)은 200이고 요청 origin·credentials·허용 메서드·허용 헤더를 돌려줌")
    void 사전_요청_허용() {
        HttpHeaders headers = webTestClient.options().uri("/mock/x")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "user_id")
                .exchange()
                .expectStatus().isOk()
                .returnResult(Void.class)
                .getResponseHeaders();

        assertThat(headers.getAccessControlAllowOrigin()).isEqualTo(ORIGIN);
        assertThat(headers.getAccessControlAllowCredentials()).isTrue();
        assertThat(headers.getAccessControlAllowMethods()).contains(HttpMethod.GET, HttpMethod.POST);
        assertThat(headers.getAccessControlAllowHeaders()).contains("user_id");
    }

    @Test
    @DisplayName("실제 응답은 trace_id를 화면 코드가 읽을 수 있게 노출함 (Access-Control-Expose-Headers)")
    void trace_id_노출() {
        HttpHeaders headers = webTestClient.get().uri("/mock/x")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange()
                .expectStatus().isOk()
                .returnResult(String.class)
                .getResponseHeaders();

        assertThat(headers.getAccessControlExposeHeaders()).containsExactly("trace_id");
        assertThat(headers.get("trace_id")).hasSize(1);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("허용하지 않은 화면 주소는 사전 요청·GET·POST 모두 403이고 Allow-Origin이 없으며 하위 호출 0건")
    @ValueSource(strings = {"http://evil.example", "http://screen.example.evil.example", "https://screen.example",
            "http://screen.example:81", "null"})
    void 허용하지_않은_주소_거절(String origin) {
        int before = DOWNSTREAM_CALLS.get();
        for (HttpMethod method : List.of(HttpMethod.OPTIONS, HttpMethod.GET, HttpMethod.POST)) {
            HttpHeaders headers = webTestClient.method(method).uri("/mock/x")
                    .header(HttpHeaders.ORIGIN, origin)
                    .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                    .exchange()
                    .expectStatus().isForbidden()
                    .returnResult(String.class)
                    .getResponseHeaders();
            assertThat(headers.containsKey(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isFalse();
        }
        assertThat(DOWNSTREAM_CALLS.get()).isEqualTo(before);
    }

    @Test
    @DisplayName("허용한 화면 주소에서 온 POST는 하위로 1건 전달됨")
    void 허용한_주소의_POST() {
        int before = DOWNSTREAM_CALLS.get();
        webTestClient.post().uri("/mock/x")
                .header(HttpHeaders.ORIGIN, "https://screen2.example:8443")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange()
                .expectStatus().isOk();
        assertThat(DOWNSTREAM_CALLS.get()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("목록의 두 번째 주소(포트 포함)도 허용됨")
    void 두번째_주소_허용() {
        webTestClient.options().uri("/mock/x")
                .header(HttpHeaders.ORIGIN, "https://screen2.example:8443")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://screen2.example:8443");
    }

    @Test
    @DisplayName("DELETE 사전 요청은 403")
    void 사전_요청_거절() {
        webTestClient.options().uri("/mock/x")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "DELETE")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    @DisplayName("하위 서비스가 다른 값의 CORS 헤더를 붙여도 Allow-Origin·Allow-Credentials는 게이트웨이 값 1개씩")
    void 하위_CORS_헤더_중복_없음() {
        // 전달 라우트에는 인증 필터가 걸리므로 유효한 테스트 토큰을 붙임
        EntityExchangeResult<String> result = webTestClient.get().uri("/mock/x")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult();
        HttpHeaders headers = result.getResponseHeaders();

        List<String> allowOrigin = headers.get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
        List<String> allowCredentials = headers.get(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS);
        assertThat(allowOrigin).as("Allow-Origin 전체 헤더: %s", headers).containsExactly(ORIGIN);
        assertThat(allowCredentials).as("Allow-Credentials 전체 헤더: %s", headers).containsExactly("true");
        // 하위 서비스 응답 본문은 그대로 전달됨
        assertThat(result.getResponseBody()).isEqualTo("{\"status\":\"success\",\"content\":{}}");
    }

    static Stream<Arguments> gatewayErrors() {
        return Stream.of(
                Arguments.of(HttpMethod.GET, "/test-error/forbidden", 403, "1002"),
                Arguments.of(HttpMethod.GET, "/test-error/runtime", 500, "9999"),
                Arguments.of(HttpMethod.POST, "/metrics/health", 405, "1009"));
    }

    @ParameterizedTest(name = "{0} {1} → {2}·{3}")
    @DisplayName("게이트웨이 자체 오류 응답(403·500·4xx)에도 Allow-Origin·Allow-Credentials가 붙음")
    @MethodSource("gatewayErrors")
    void 게이트웨이_오류_CORS(HttpMethod method, String path, int status, String errorCode) throws Exception {
        EntityExchangeResult<String> result = webTestClient.method(method).uri(path)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .exchange()
                .expectStatus().isEqualTo(status)
                .expectBody(String.class)
                .returnResult();

        HttpHeaders headers = result.getResponseHeaders();
        assertThat(headers.get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).containsExactly(ORIGIN);
        assertThat(headers.get(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).containsExactly("true");
        JsonNode root = new ObjectMapper().readTree(result.getResponseBody());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo(errorCode);
    }

    @Test
    @DisplayName("없는 경로는 404·공통 응답 형식(ApiResponse)의 오류(1003)이고 CORS Allow-Origin 헤더가 붙음")
    void 없는_경로_CORS() throws Exception {
        EntityExchangeResult<String> result = webTestClient.get().uri("/no-such-path")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody(String.class)
                .returnResult();

        assertThat(result.getResponseHeaders().get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).containsExactly(ORIGIN);
        JsonNode root = new ObjectMapper().readTree(result.getResponseBody());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo("1003");
    }
}
