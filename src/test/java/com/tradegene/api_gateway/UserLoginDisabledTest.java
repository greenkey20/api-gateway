package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.support.TestJwtTokens;

/** 로그인 API와 관리 API는 기본 설정에서 꺼져 있고, 꺼져 있으면 404·1003인지 확인함. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class UserLoginDisabledTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("기본 설정(gateway.login.enabled=false)에서 로그인 API는 404·1003")
    void 기본_설정에서_404() {
        assertThat(environment.getProperty("gateway.login.enabled")).isEqualTo("false");

        webTestClient.post().uri("/api/user/login")
                .bodyValue(Map.of("user_defined_field", "E1", "password", "test-only-password"))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.content.errorCode").isEqualTo("1003");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("기본 설정(gateway.admin.enabled=false)에서 관리 API는 토큰이 있어도 없어도 404·1003")
    @ValueSource(strings = {"/api/api/register", "/api/api/modify", "/api/api/cancel", "/api/api/scroll"})
    void 관리_API도_404(String path) {
        assertThat(environment.getProperty("gateway.admin.enabled")).isEqualTo("false");

        webTestClient.post().uri(path).bodyValue(Map.of("api_id", 1))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.content.errorCode").isEqualTo("1003");
        webTestClient.post().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken())
                .bodyValue(Map.of("api_id", 1))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.content.errorCode").isEqualTo("1003");
    }
}
