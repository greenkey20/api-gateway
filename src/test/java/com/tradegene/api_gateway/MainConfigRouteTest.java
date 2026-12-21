package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;

/**
 * src/main 설정 확인: 테스트 라우트(@DynamicPropertySource)를 넣지 않고 src/main 설정만으로 뜬 컨텍스트에는 라우트가 하나도 없음.
 * 정적 라우트는 테스트에서만 넣는다는 결정을 지키는지 봄 (실제 라우트는 정책 관리 단계에서 정함).
 */
@SpringBootTest
class MainConfigRouteTest {

    @Autowired
    private RouteLocator routeLocator;

    @Autowired
    private GatewayProperties gatewayProperties;

    @Test
    @DisplayName("src/main 설정만으로 뜬 컨텍스트의 라우트는 0개 (설정 값·실제 라우트 목록 모두)")
    void 기본_설정_라우트_없음() {
        // 테스트 스레드에서 라우트 목록을 모아 확인함 (이벤트 루프 아님)
        List<Route> routes = routeLocator.getRoutes().collectList().block(Duration.ofSeconds(5));

        assertThat(gatewayProperties.getRoutes()).isEmpty();
        assertThat(routes).isEmpty();
    }
}
