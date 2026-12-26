package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 예약 경로 테스트 (ADR-008 4절): 게이트웨이 자신이 처리하는 앞부분(/admin·/api·/metrics)으로 온 요청은
 * 모든 경로를 받는 라우트(Path=/**)가 있어도 하위 서비스로 넘어가지 않고 404·1003으로 거절되는지 확인함.
 * 앞부분 비교는 디코딩한 첫 경로 조각 단위·대소문자 무시 (/apix는 예약 경로가 아님).
 * 경로 매개변수(;…)는 떼고 비교하고, 점 조각(.·..)이 하나라도 있으면 거절함 (fail closed).
 * 경로를 그대로 보내려고(%·//·점 조각 유지) 요청 주소를 URI 객체로 넘김. URI 객체로도 보낼 수 없는 잘못된 퍼센트 인코딩은 소켓으로 직접 보냄.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class ReservedPathFilterTest {

    private static MockDownstreamServer mockDownstream;

    @LocalServerPort
    private int port;

    private WebTestClient webTestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void catchAllRoute(DynamicPropertyRegistry registry) {
        mockDownstream = MockDownstreamServer.start()
                .stub("/apix/y", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body("{\"forwarded\":true}".getBytes(StandardCharsets.UTF_8)));

        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "reserved-path-test-catch-all");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", mockDownstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/**");
    }

    @AfterAll
    static void stopMockDownstream() {
        if (mockDownstream != null) {
            mockDownstream.stop();
        }
    }

    @BeforeEach
    void bindToServer() {
        webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
        mockDownstream.clearReceived();
    }

    private URI gatewayUri(String rawPath) {
        return URI.create("http://localhost:" + port + rawPath);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("예약 경로(/metrics·/api·/admin, 대소문자·퍼센트 인코딩·빈 조각 포함)는 404·1003이고 하위 서비스로 넘어가지 않음")
    @ValueSource(strings = {"/metrics/env", "/api/x", "/admin/x", "/API/x", "/%61pi/x", "//api/x"})
    void 예약_경로_거절(String rawPath) throws Exception {
        EntityExchangeResult<byte[]> result = webTestClient.get().uri(gatewayUri(rawPath))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .returnResult();

        JsonNode root = objectMapper.readTree(result.getResponseBodyContent());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo("1003");
        assertThat(mockDownstream.receivedCount()).as("목 서버가 받은 요청 %s", mockDownstream.receivedRequests())
                .isZero();
    }

    private void assertRejected1003(String rawPath) throws Exception {
        EntityExchangeResult<byte[]> result = webTestClient.get().uri(gatewayUri(rawPath))
                .exchange()
                .expectBody()
                .returnResult();

        assertThat(result.getStatus().value()).as("%s 상태 (목 서버가 받은 요청 %s)", rawPath, mockDownstream.receivedRequests())
                .isEqualTo(404);
        JsonNode root = objectMapper.readTree(result.getResponseBodyContent());
        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo("1003");
        assertThat(mockDownstream.receivedCount()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("첫 조각에 경로 매개변수(;…)를 붙인 예약 경로도 404·1003이고 하위 서비스로 넘어가지 않음")
    @ValueSource(strings = {"/api;x=1/foo", "/metrics;a/env", "/admin;b/x", "/API;v/x"})
    void 경로_매개변수_우회_거절(String rawPath) throws Exception {
        assertRejected1003(rawPath);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("점 조각(.·.., 퍼센트 인코딩 포함)이 있는 경로는 404·1003이고, 그 원문 경로가 정규화되지 않고 게이트웨이에 도달함")
    @ValueSource(strings = {"/./api/x", "/z/../api/x", "/%2e/api/x", "/%2E%2E/api/x"})
    void 점_조각_거절(String rawPath, CapturedOutput output) throws Exception {
        assertRejected1003(rawPath);

        assertReachedAsIs(rawPath, output);
    }

    /** 전역 예외 처리기(GatewayErrorWebExceptionHandler)의 거절 로그 문구 "요청 거절 … path=<경로> "에 기대어 확인함 → 그 문구가 바뀌면 이 확인도 고쳐야 함 */
    private static void assertReachedAsIs(String rawPath, CapturedOutput output) {
        // 게이트웨이 거절 로그의 path가 보낸 원문과 같음 → 클라이언트·서버가 경로를 정규화·디코딩하지 않고 필터까지 왔음
        assertThat(output.getOut().lines().filter(line -> line.contains("요청 거절"))
                .anyMatch(line -> line.contains("path=" + rawPath + " "))).as("거절 로그").isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("디코딩하면 / 또는 \\가 되는 조각(%2F·%5C)이 있는 경로는 404·1003이고, 그 원문 경로가 디코딩되지 않고 게이트웨이에 도달함")
    @ValueSource(strings = {"/api%2Fx", "/metrics%2Fenv", "/admin%5Cx"})
    void 인코딩된_구분자_조각_거절(String rawPath, CapturedOutput output) throws Exception {
        assertRejected1003(rawPath);

        assertReachedAsIs(rawPath, output);
    }

    @Test
    @DisplayName("경로 매개변수만 있는 조각(/;/api/x) 뒤의 예약 경로도 404·1003이고 하위 서비스로 넘어가지 않음")
    void 매개변수_단독_조각_거절(CapturedOutput output) throws Exception {
        assertRejected1003("/;/api/x");

        assertReachedAsIs("/;/api/x", output);
    }

    /** 요청 줄을 그대로 소켓으로 보내고 응답 전체를 받음 (URI 객체로 만들 수 없는 경로용, 테스트 스레드에서만 부름). */
    private String sendRaw(String rawPath) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 5000);
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(("GET " + rawPath + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            in.transferTo(response);
            return response.toString(StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("잘못된 퍼센트 인코딩(/%zz/x)은 필터에 오기 전에 프레임워크가 400으로 거절하고 하위 서비스로 넘어가지 않음")
    void 잘못된_퍼센트_인코딩_거절() throws Exception {
        String response = sendRaw("/%zz/x");

        // 요청 주소를 만들지 못한 요청은 Spring WebFlux 서버 어댑터(ReactorHttpHandlerAdapter)가 바로 400으로 끝냄
        // → 전역 예외 처리기를 거치지 않아 공통 응답 형식이 아님 (실행으로 확인한 현재 동작: 빈 본문). 형식은 단언하지 않음
        assertThat(response.lines().findFirst().orElse("")).as("응답 전체: %s", response)
                .startsWith("HTTP/1.1 400");
        assertThat(mockDownstream.receivedCount()).isZero();
    }

    @Test
    @DisplayName("첫 조각이 예약어로 시작하기만 하는 /apix/y는 하위 서비스로 전달됨")
    void 조각_단위_비교_apix_전달() {
        // 전달 라우트에는 인증 필터가 걸리므로 유효한 테스트 토큰을 붙임 (예약 경로 거절 경우는 토큰 없이 보냄)
        webTestClient.get().uri(gatewayUri("/apix/y"))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("{\"forwarded\":true}");

        assertThat(mockDownstream.receivedCount()).isEqualTo(1);
        assertThat(mockDownstream.receivedRequests().get(0).path()).isEqualTo("/apix/y");
    }

    @Test
    @DisplayName("게이트웨이 자신의 헬스 경로 /metrics/health는 그대로 200")
    void 헬스_경로_유지() {
        webTestClient.get().uri(gatewayUri("/metrics/health"))
                .exchange()
                .expectStatus().isOk();

        assertThat(mockDownstream.receivedCount()).isZero();
    }
}
