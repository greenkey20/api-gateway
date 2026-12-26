package com.tradegene.api_gateway.commandservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.domain.code.RouteSourceCode;

/** 라우트 원천 설정 값. */
class RouteConfigTest {

    private static RouteSourceCode routeSourceCode(String source) {
        RouteConfig routeConfig = new RouteConfig();
        ReflectionTestUtils.setField(routeConfig, "source", source);
        return routeConfig.routeSourceCode();
    }

    @Test
    @DisplayName("properties, compare, database만 받음")
    void 정한_값() {
        assertThat(routeSourceCode("properties")).isEqualTo(RouteSourceCode.PROPERTIES);
        assertThat(routeSourceCode("compare")).isEqualTo(RouteSourceCode.COMPARE);
        assertThat(routeSourceCode("database")).isEqualTo(RouteSourceCode.DATABASE);
    }

    @ParameterizedTest(name = "[{0}]")
    @DisplayName("그 밖의 값은 다른 값으로 대신하지 않고 기동 실패")
    @ValueSource(strings = {"", " ", "db", "DATABASE", "database "})
    void 다른_값(String source) {
        assertThatThrownBy(() -> routeSourceCode(source))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("gateway.route.source");
    }
}
