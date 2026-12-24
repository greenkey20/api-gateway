package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.web.reactive.server.WebTestClient.RequestHeadersSpec;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.ReceivedRequest;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 서비스 단위 라우트 테스트: /app/<서비스>/** 에서 앞 두 칸을 떼고 전달하는지, 신원 헤더 교체·인증 정보 제거가 그대로인지,
 * 토큰 없음·없는 서비스가 거절되는지, 로그인으로 받은 토큰으로 조회와 주문이 전달되는지 확인함.
 * 라우트 모양은 application-dev.properties와 같음 (그 파일의 값은 DevRouteConfigTest가 확인함).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ServiceRouteTest {

    private static final String OK = "{\"status\":\"success\",\"content\":{}}";

    private static MockDownstreamServer bondOrder;

    private static MockDownstreamServer common;

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        Stub ok = Stub.status(200).header(HttpHeaders.CONTENT_TYPE, "application/json").body(OK.getBytes());
        bondOrder = MockDownstreamServer.start()
                .stub("/api/bond-order/detail", ok)
                .stub("/api/bond-order/register", ok);
        common = MockDownstreamServer.start()
                .stub("/api/user/login", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .header(HttpHeaders.SET_COOKIE, "test_token=" + TestJwtTokens.validToken() + "; Path=/; HttpOnly")
                        .body(OK.getBytes()));
        addRoute(registry, 0, "bond-order", bondOrder);
        addRoute(registry, 1, "common", common);
        registry.add("gateway.login.enabled", () -> "true");
        registry.add("gateway.common.url", common::baseUrl);
    }

    private static void addRoute(DynamicPropertyRegistry registry, int index, String service, MockDownstreamServer server) {
        String prefix = "spring.cloud.gateway.server.webflux.routes[" + index + "].";
        registry.add(prefix + "id", () -> service);
        registry.add(prefix + "predicates[0]", () -> "Path=/app/" + service + "/**");
        registry.add(prefix + "filters[0]", () -> "StripPrefix=2");
        registry.add(prefix + "uri", server::baseUrl);
    }

    @AfterAll
    static void stopServers() {
        bondOrder.stop();
        common.stop();
    }

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
        bondOrder.clearReceived();
        common.clearReceived();
    }

    private void assertRejected(RequestHeadersSpec<?> request, int status, String errorCode) throws Exception {
        byte[] body = request.exchange().expectStatus().isEqualTo(status).expectBody().returnResult().getResponseBodyContent();
        assertThat(objectMapper.readTree(body).path("content").path("errorCode").asText()).isEqualTo(errorCode);
        assertThat(bondOrder.receivedCount() + common.receivedCount()).isZero();
    }

    private String login() throws Exception {
        EntityExchangeResult<byte[]> result = webTestClient.post().uri("/api/user/login")
                .bodyValue(Map.of("user_defined_field", TestJwtTokens.EMPLOYEE_NUMBER, "password", "test-only-password"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult();
        return objectMapper.readTree(result.getResponseBodyContent()).path("content").path("access_token").asText();
    }

    @Test
    @DisplayName("로그인으로 받은 토큰으로 조회와 주문을 부르면 앞 두 칸을 뗀 경로로 1건씩 전달되고 신원 헤더는 검증 값, 인증 정보는 빠짐")
    void 로그인_토큰으로_조회와_주문() throws Exception {
        String token = login();

        webTestClient.get().uri("/app/bond-order/api/bond-order/detail?id=3")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("user_id", "1")
                .cookie("test_token", "x")
                .exchange().expectStatus().isOk();
        webTestClient.post().uri("/app/bond-order/api/bond-order/register")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("employee_number", "FORGED")
                .bodyValue(Map.of("quantity", 1))
                .exchange().expectStatus().isOk();

        assertThat(bondOrder.receivedRequests()).extracting(ReceivedRequest::method, ReceivedRequest::path, ReceivedRequest::query)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("GET", "/api/bond-order/detail", "id=3"),
                        org.assertj.core.groups.Tuple.tuple("POST", "/api/bond-order/register", null));
        assertThat(bondOrder.receivedRequests()).allSatisfy(received -> {
            assertThat(received.headers().get("user_id")).containsExactly(TestJwtTokens.USER_ID);
            assertThat(received.headers().get("employee_number")).containsExactly(TestJwtTokens.EMPLOYEE_NUMBER);
            assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
            assertThat(received.headers().containsKey(HttpHeaders.COOKIE)).isFalse();
        });
    }

    @Test
    @DisplayName("토큰이 없으면 401·1001, 하위 0건")
    void 토큰_없음_401() throws Exception {
        assertRejected(webTestClient.get().uri("/app/bond-order/api/bond-order/detail"), 401, "1001");
    }

    @Test
    @DisplayName("라우트로 가는 common 로그인 경로도 토큰이 없으면 401·1001, common 0건")
    void 라우트의_common_로그인도_401() throws Exception {
        assertRejected(webTestClient.post().uri("/app/common/api/user/login").bodyValue(Map.of("password", "x")), 401, "1001");
    }

    @Test
    @DisplayName("등록하지 않은 서비스는 유효한 토큰이 있어도 404·1003")
    void 없는_서비스_404() throws Exception {
        assertRejected(webTestClient.get().uri("/app/no-such-service/api/x")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken()), 404, "1003");
    }
}
