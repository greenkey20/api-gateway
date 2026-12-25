package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.TestJwtTokens;
import com.tradegene.api_gateway.web.RequestAttributes;

/**
 * DB에 연결할 수 없을 때: 게이트웨이는 뜨고 헬스·로그인·라우트 전달은 그대로 되며 저장소 호출만 오류임.
 * DB 주소는 테스트 설정의 연결되지 않는 주소(127.0.0.1:1). 확인할 때마다 저장소를 먼저 불러 DB 오류가 난 상태에서 봄.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "gateway.login.enabled=true")
@AutoConfigureWebTestClient(timeout = "20s")
class DatabaseUnavailableTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static final String BODY = "{\"status\":\"success\",\"content\":{}}";

    private static MockDownstreamServer downstream;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ApiReader apiReader;

    @Autowired
    private ApiStore apiStore;

    private Throwable readError;

    @DynamicPropertySource
    static void downstream(DynamicPropertyRegistry registry) {
        downstream = MockDownstreamServer.start()
                .stub("/api/user/login", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .header(HttpHeaders.SET_COOKIE, "test_token=" + TestJwtTokens.validToken() + "; Path=/; HttpOnly")
                        .body(BODY.getBytes(StandardCharsets.UTF_8)))
                .stub("/mock/items", Stub.status(200)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body(BODY.getBytes(StandardCharsets.UTF_8)));

        registry.add("gateway.common.url", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].id", () -> "database-unavailable-test");
        registry.add("spring.cloud.gateway.server.webflux.routes[0].uri", downstream::baseUrl);
        registry.add("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", () -> "Path=/mock/**");
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    @BeforeEach
    void DB_오류_상태() {
        readError = catchThrowable(() -> apiReader.findByCancelYn("N").collectList().block(LIMIT));
        assertThat(readError).isNotNull();
    }

    @ParameterizedTest(name = "{0} → 200 UP")
    @DisplayName("DB가 없어도 준비 상태·생존·전체 헬스는 200과 UP")
    @ValueSource(strings = {"/metrics/health/readiness", "/metrics/health/liveness", "/metrics/health"})
    void 헬스_정상(String path) {
        webTestClient.get().uri(path)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    @DisplayName("DB가 없어도 로그인은 성공하고 게이트웨이 토큰을 돌려줌")
    void 로그인_정상() {
        webTestClient.post().uri("/api/user/login")
                .bodyValue(Map.of("user_defined_field", TestJwtTokens.EMPLOYEE_NUMBER, "password", "test-only-password"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("success")
                .jsonPath("$.content.access_token").isNotEmpty();
    }

    @Test
    @DisplayName("DB가 없어도 라우트 전달은 하위 서비스 응답을 그대로 돌려줌")
    void 라우트_전달_정상() {
        webTestClient.get().uri("/mock/items")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo(BODY);
    }

    @Test
    @DisplayName("조회와 저장은 모두 오류이고, 예외 문구(응답에 나갈 수 있는 값)에 DB 주소·사용자가 없음")
    void 저장소만_오류() {
        Throwable findError = catchThrowable(() -> apiReader.findByApiId(1L).block(LIMIT));
        Throwable saveError = catchThrowable(() -> apiStore.save(new Api())
                .contextWrite(context -> context.put(RequestAttributes.EMPLOYEE_NUMBER, "E10001")).block(LIMIT));

        for (Throwable error : List.of(readError, findError, saveError)) {
            assertThat(error).hasStackTraceContaining("Connection refused");
            assertThat(error.getMessage()).doesNotContain("127.0.0.1", ":1", "test-only-unused");
        }
    }
}
