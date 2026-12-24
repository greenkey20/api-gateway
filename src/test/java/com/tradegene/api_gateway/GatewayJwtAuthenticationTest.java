package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.ReceivedRequest;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

import io.jsonwebtoken.SignatureAlgorithm;

/**
 * 게이트웨이 토큰(HS384) 인증 테스트: 유효한 토큰은 통과해 신원 헤더가 검증 값으로 바뀌고,
 * 만료·클레임 누락·변조·다른 키·알고리즘 변경·발급처 교차는 401·1001이며 하위 서비스로 가지 않는지 확인함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayJwtAuthenticationTest {

    private static final String PATH = "/mock/items";

    private static MockDownstreamServer mockDownstream;

    @LocalServerPort
    private int port;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void mockRoute(DynamicPropertyRegistry registry) {
        mockDownstream = MockDownstreamServer.start().stub(PATH, Stub.status(200).body("ok".getBytes()));
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "gateway-jwt-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", mockDownstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
    }

    @AfterAll
    static void stopMockDownstream() {
        mockDownstream.stop();
    }

    @BeforeEach
    void clear() {
        mockDownstream.clearReceived();
    }

    private EntityExchangeResult<byte[]> get(Consumer<HttpHeaders> headers) {
        return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build()
                .get().uri(PATH)
                .headers(headers)
                .exchange()
                .expectBody()
                .returnResult();
    }

    private static Consumer<HttpHeaders> bearer(String token) {
        return headers -> headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private void assertRejected(EntityExchangeResult<byte[]> result) throws Exception {
        assertThat(result.getStatus().value()).isEqualTo(401);
        assertThat(objectMapper.readTree(result.getResponseBodyContent()).path("content").path("errorCode").asText())
                .isEqualTo("1001");
        assertThat(mockDownstream.receivedCount()).isZero();
    }

    private static Instant future() {
        return Instant.now().plus(Duration.ofHours(1));
    }

    private static Map<String, Object> claimsWith(String name, Object value) {
        Map<String, Object> claims = TestJwtTokens.gatewayClaims();
        if (value == null) {
            claims.remove(name);
        } else {
            claims.put(name, value);
        }
        return claims;
    }

    @Test
    @DisplayName("유효한 게이트웨이 토큰은 통과하고, 위조한 신원 헤더는 검증 값 1개씩으로 바뀌며 Authorization·인증 쿠키는 빠짐")
    void 유효한_토큰_통과() {
        EntityExchangeResult<byte[]> result = get(bearer(TestJwtTokens.validGatewayToken()).andThen(headers -> {
            headers.add("user_id", "1");
            headers.add("employee_number", "FORGED");
            headers.add("entity_id", "7");
            headers.add(HttpHeaders.COOKIE, "test_token=x; jwt_token=y; keep=1");
        }));

        assertThat(result.getStatus().value()).isEqualTo(200);
        assertThat(mockDownstream.receivedCount()).isEqualTo(1);
        ReceivedRequest received = mockDownstream.receivedRequests().get(0);
        assertThat(received.headers().get("user_id")).containsExactly(TestJwtTokens.USER_ID);
        assertThat(received.headers().get("employee_number")).containsExactly(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThat(received.headers().get("entity_id")).containsExactly("7");
        assertThat(received.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
        assertThat(received.headers().get(HttpHeaders.COOKIE)).containsExactly("keep=1");
    }

    static Stream<Arguments> rejectedTokens() {
        String employee = TestJwtTokens.EMPLOYEE_NUMBER;
        String gatewayKey = TestJwtTokens.GATEWAY_TEST_SECRET;
        Map<String, Object> claims = TestJwtTokens.gatewayClaims();
        String valid = TestJwtTokens.validGatewayToken();
        String payloadAndSignature = valid.substring(valid.indexOf('.'));
        return Stream.of(
                Arguments.of("만료", TestJwtTokens.hs384Gateway(claims, employee, Instant.now().minusSeconds(1))),
                Arguments.of("exp 없음", TestJwtTokens.hs384Gateway(claims, employee, null)),
                Arguments.of("sub 없음", TestJwtTokens.hs384Gateway(claims, null, future())),
                Arguments.of("sub 줄바꿈", TestJwtTokens.hs384Gateway(claims, "E1\nX", future())),
                Arguments.of("userId 없음", TestJwtTokens.hs384Gateway(claimsWith("userId", null), employee, future())),
                Arguments.of("userId 0", TestJwtTokens.hs384Gateway(claimsWith("userId", "0"), employee, future())),
                Arguments.of("iss 없음", TestJwtTokens.hs384Gateway(claimsWith("iss", null), employee, future())),
                Arguments.of("iss 다름", TestJwtTokens.hs384Gateway(claimsWith("iss", "other"), employee, future())),
                Arguments.of("iss = auth 발급자",
                        TestJwtTokens.hs384Gateway(claimsWith("iss", TestJwtTokens.AUTH_ISSUER), employee, future())),
                Arguments.of("본문 변조", TestJwtTokens.gatewayTamperedPayload()),
                Arguments.of("서명 없음", valid.substring(0, valid.lastIndexOf('.') + 1)),
                Arguments.of("zip 헤더", TestJwtTokens.gatewayCompressed()),
                Arguments.of("다른 키", TestJwtTokens.sign(TestJwtTokens.OTHER_SECRET, SignatureAlgorithm.HS384, claims,
                        employee, future())),
                Arguments.of("common 키로 HS384", TestJwtTokens.sign(TestJwtTokens.TEST_SECRET, SignatureAlgorithm.HS384,
                        claims, employee, future())),
                Arguments.of("auth 키로 HS384", TestJwtTokens.sign(TestJwtTokens.AUTH_TEST_SECRET, SignatureAlgorithm.HS384,
                        claims, employee, future())),
                Arguments.of("게이트웨이 키로 HS512", TestJwtTokens.sign(gatewayKey, SignatureAlgorithm.HS512, claims,
                        employee, future())),
                Arguments.of("게이트웨이 키로 HS256", TestJwtTokens.sign(gatewayKey, SignatureAlgorithm.HS256, claims,
                        employee, future())),
                Arguments.of("헤더 alg만 HS512로", TestJwtTokens.base64UrlJson("{\"alg\":\"HS512\"}") + payloadAndSignature),
                Arguments.of("헤더 alg만 HS256으로", TestJwtTokens.base64UrlJson("{\"alg\":\"HS256\"}") + payloadAndSignature),
                Arguments.of("헤더 alg만 none으로", TestJwtTokens.base64UrlJson("{\"alg\":\"none\"}") + payloadAndSignature),
                Arguments.of("common 토큰 헤더를 HS384로", TestJwtTokens.replaceHeaderSegment(TestJwtTokens.validToken(),
                        TestJwtTokens.base64UrlJson("{\"alg\":\"HS384\"}"))),
                Arguments.of("auth 토큰 헤더를 HS384로", TestJwtTokens.replaceHeaderSegment(TestJwtTokens.validAuthToken(),
                        TestJwtTokens.base64UrlJson("{\"alg\":\"HS384\"}"))));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("잘못된 게이트웨이 토큰은 401·1001, 하위 0건")
    @MethodSource("rejectedTokens")
    void 잘못된_토큰_거절(String name, String token) throws Exception {
        assertRejected(get(bearer(token)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("게이트웨이 토큰을 common·auth 쿠키로 보내면 401·1001 (쿠키 이름의 발급처 규칙으로만 검증)")
    @MethodSource("credentialCookies")
    void 쿠키로_보낸_게이트웨이_토큰_거절(String cookieName) throws Exception {
        assertRejected(get(headers -> headers.add(HttpHeaders.COOKIE, cookieName + "=" + TestJwtTokens.validGatewayToken())));
    }

    static Stream<String> credentialCookies() {
        return Stream.of("test_token", "jwt_token");
    }
}
