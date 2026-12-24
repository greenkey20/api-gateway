package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.web.reactive.server.WebTestClient;

/** 로그인 API는 기본 설정에서 꺼져 있고, 꺼져 있으면 404·1003인지 확인함. */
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
}
