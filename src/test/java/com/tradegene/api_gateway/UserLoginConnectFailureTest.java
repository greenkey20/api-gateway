package com.tradegene.api_gateway;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Map;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.exception.ErrorInfo;

/** common에 연결할 수 없을 때 로그인 API가 503·1005로 답하고 내부 주소를 드러내지 않는지 확인함. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "gateway.login.enabled=true")
@AutoConfigureWebTestClient(timeout = "20s")
class UserLoginConnectFailureTest {

    // 포트만 잡아 두고 연결을 받지 않는 소켓 = 멈춘 common
    private static Socket notListeningPort;

    @Autowired
    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void commonUrl(DynamicPropertyRegistry registry) {
        try {
            notListeningPort = new Socket();
            notListeningPort.bind(new InetSocketAddress("127.0.0.1", 0));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        registry.add("gateway.common.url", () -> "http://127.0.0.1:" + notListeningPort.getLocalPort());
    }

    @AfterAll
    static void closePort() throws IOException {
        notListeningPort.close();
    }

    @Test
    @DisplayName("common 연결 실패는 503·1005, extraMessage는 고정 문구")
    void 연결_실패_1005() {
        webTestClient.post().uri("/api/user/login")
                .bodyValue(Map.of("user_defined_field", "E1", "password", "test-only-password"))
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectBody()
                .jsonPath("$.content.errorCode").isEqualTo("1005")
                .jsonPath("$.content.extraMessage").value(Matchers.equalTo(ErrorInfo.ERROR_1005.getMessage()));
    }
}
