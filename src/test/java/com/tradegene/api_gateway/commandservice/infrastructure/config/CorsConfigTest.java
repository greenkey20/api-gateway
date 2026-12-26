package com.tradegene.api_gateway.commandservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.cors.reactive.CorsWebFilter;

import reactor.core.publisher.Mono;

/** 허용 화면 주소 설정 테스트 (ADR-038): 없거나 주소 모양이 아니면 기동 실패, 비워 두면 허용할 화면 없이 기동함. */
class CorsConfigTest {

    private static final String PROPERTY = "gateway.cors.allowed-origins";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(CorsConfig.class);

    @Test
    @DisplayName("설정이 없으면 기동 실패")
    void 설정_없음() {
        contextRunner.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(PROPERTY);
        });
    }

    @ParameterizedTest
    @DisplayName("*나 주소 모양이 아닌 값이 하나라도 있으면 기동 실패")
    @ValueSource(strings = {"*", "http://*", "http://a.example,*", "a.example", "http://a.example/", "http://a.example/path",
            "ws://a.example", "http://a.example,", "null"})
    void 틀린_값(String value) {
        contextRunner.withPropertyValues(PROPERTY + "=" + value).run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @DisplayName("비워 두거나 주소를 쉼표로 적으면 기동함")
    @ValueSource(strings = {"", "http://a.example", "http://a.example:31000, https://b.example"})
    void 맞는_값(String value) {
        contextRunner.withPropertyValues(PROPERTY + "=" + value).run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("비워 두면 Origin이 있는 요청은 모두 403, Origin이 없는 요청(SDK)은 통과")
    void 빈_값이면_화면은_모두_거절() {
        contextRunner.withPropertyValues(PROPERTY + "=").run(context -> {
            CorsWebFilter filter = context.getBean(CorsWebFilter.class);
            assertThat(passes(filter, MockServerHttpRequest.get("http://gateway.example/app/a").header("Origin", "http://a.example"))).isFalse();
            assertThat(passes(filter, MockServerHttpRequest.get("http://gateway.example/app/a"))).isTrue();
        });
    }

    private boolean passes(CorsWebFilter filter, MockServerHttpRequest.BaseBuilder<?> request) {
        AtomicBoolean passed = new AtomicBoolean();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        filter.filter(exchange, ignored -> Mono.fromRunnable(() -> passed.set(true))).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(passed.get() ? null : HttpStatus.FORBIDDEN);
        return passed.get();
    }

    @Test
    @DisplayName("공통 설정: 허용 화면 주소는 두지 않음(프로필마다 적음), 요청 헤더 한도 32KB, 웹소켓 메시지 한도 1MB")
    void 기본값() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(in);
        }
        assertThat(properties).doesNotContainKey(PROPERTY);
        assertThat(properties.getProperty("server.max-http-request-header-size")).isEqualTo("32KB");
        assertThat(properties.getProperty("spring.cloud.gateway.server.webflux.httpclient.websocket.max-frame-payload-length"))
                .isEqualTo("1048576");
    }
}
