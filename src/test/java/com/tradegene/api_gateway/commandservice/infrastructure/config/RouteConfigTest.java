package com.tradegene.api_gateway.commandservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;

/** 라우트 원천 설정 값. */
class RouteConfigTest {

    private static final String PROPERTY = "gateway.route.source";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withBean(GatewayProperties.class)
            .withBean(RouteCacheStore.class, () -> mock(RouteCacheStore.class))
            .withUserConfiguration(RouteConfig.class);

    @ParameterizedTest(name = "[{0}]")
    @DisplayName("properties, compare, database만 받음")
    @ValueSource(strings = {"properties", "compare", "database"})
    void 정한_값(String source) {
        contextRunner.withPropertyValues(PROPERTY + "=" + source).run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest(name = "[{0}]")
    @DisplayName("그 밖의 값은 다른 값으로 대신하지 않고 기동 실패")
    @ValueSource(strings = {"", " ", "db", "DATABASE"})
    void 다른_값(String source) {
        contextRunner.withPropertyValues(PROPERTY + "=" + source).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(PROPERTY + " 설정은 properties, compare, database 중 하나여야 함");
        });
    }

    /** withPropertyValues는 값 끝의 공백을 떼므로 설정 원천에 직접 넣음 */
    @Test
    @DisplayName("끝에 공백이 있는 값도 고쳐 읽지 않고 기동 실패")
    void 끝에_공백() {
        contextRunner.withInitializer(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("test", Map.of(PROPERTY, "database "))))
                .run(context -> assertThat(context).hasFailed());
    }
}
