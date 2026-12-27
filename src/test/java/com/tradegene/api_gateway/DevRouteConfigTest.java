package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.service.RouteDomainService;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway.RouteReaderImpl;
import com.tradegene.api_gateway.support.FakeApiReader;
import com.tradegene.api_gateway.support.FakeRouteCacheStore;

/**
 * application-dev.properties의 라우트 설정 확인: 서비스 30개가 빠짐·중복 없이 /app/<서비스>/** → http://<서비스>:8000 (앞 두 칸 제거).
 * 이 파일에는 서명 키가 있음 → 확인할 키가 아닌 설정은 읽는 순간 버려 변수·실패 문구에 남지 않게 함.
 * Git 사본에는 파일이 없으므로 그때는 건너뜀.
 */
class DevRouteConfigTest {

    private static final String ROUTE_PREFIX = "spring.cloud.gateway.server.webflux.routes[";

    private static final List<String> SERVICES = List.of(
            "bond-order", "bond-market-making-order", "bond-execution-result-query", "bond-algorithm", "bond-algorithm-query",
            "batch-scheduler", "algorithm-simulator", "common", "common-query", "data-management", "data-management-query",
            "market-indicator-management", "market-indicator-management-query", "risk-management", "risk-management-query",
            "portfolio", "portfolio-query", "rule", "rule-query", "kill-switch-order", "kill-switch-order-query",
            "krx-bond-interface", "krx-bond-interface-query", "fix-engine-interface", "fix-engine-interface-query",
            "legacy-interface", "derivative-order", "derivative-execution-result-query",
            "websocket", "krx-bond-market-data-socket");

    /** prefix로 시작하는 키만 담는 Properties. */
    private static final class FilteredProperties extends Properties {

        private static final long serialVersionUID = 1L;

        private final String prefix;

        private FilteredProperties(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public synchronized Object put(Object key, Object value) {
            return String.valueOf(key).startsWith(prefix) ? super.put(key, value) : null;
        }
    }

    private Properties devRoutes() throws IOException {
        return devProperties(ROUTE_PREFIX);
    }

    private Properties devProperties(String prefix) throws IOException {
        InputStream in = getClass().getResourceAsStream("/application-dev.properties");
        assumeTrue(in != null, "application-dev.properties 없음 (Git 사본)");
        Properties properties = new FilteredProperties(prefix);
        try (in) {
            properties.load(in);
        }
        return properties;
    }

    @Test
    @DisplayName("dev에서는 관리 API를 켜지 않음")
    void 관리_API는_꺼_둠() throws IOException {
        assertThat(devProperties("gateway.admin.").getProperty("gateway.admin.enabled", "false")).isEqualTo("false");
    }

    @Test
    @DisplayName("dev 라우트는 서비스 30개이고 id·경로가 겹치지 않으며 주소·StripPrefix=2가 정한 모양과 같음")
    void dev_라우트_30개() throws IOException {
        Properties routes = devRoutes();

        Map<String, String> expected = new TreeMap<>();
        Map<String, String> actual = new TreeMap<>();
        routes.stringPropertyNames().forEach(key -> {
            // 번호는 순서일 뿐이므로 같은 번호의 id로 바꿔 비교함
            int end = key.indexOf(']');
            String id = routes.getProperty(key.substring(0, end + 1) + ".id");
            // id가 겹치면 같은 키가 두 번 나옴
            String previous = actual.put(id + key.substring(end + 1), routes.getProperty(key));
            assertThat(previous).as("겹치는 라우트 id %s", id).isNull();
        });
        SERVICES.forEach(service -> {
            expected.put(service + ".id", service);
            expected.put(service + ".predicates[0]", "Path=/app/" + service + "/**");
            expected.put(service + ".filters[0]", "StripPrefix=2");
            expected.put(service + ".uri", "http://" + service + ":8000");
        });

        assertThat(SERVICES).hasSize(30).doesNotHaveDuplicates();
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    @DisplayName("DB에 서비스 단위 30행을 넣으면 dev 설정 파일과 같은 라우트가 만들어짐")
    void DB_30행과_같음() throws IOException {
        GatewayProperties gatewayProperties = new Binder(new MapConfigurationPropertySource(devRoutes()))
                .bind(GatewayProperties.PREFIX, GatewayProperties.class).get();
        FakeApiReader apiReader = new FakeApiReader(
                IntStream.range(0, SERVICES.size()).mapToObj(i -> FakeApiReader.serviceRow(i + 1, SERVICES.get(i))).toList());
        RouteReaderImpl routeReader = new RouteReaderImpl(gatewayProperties);
        Duration limit = Duration.ofSeconds(10);
        RouteDomainService routeDomainService = new RouteDomainService(apiReader, routeReader, new FakeRouteCacheStore());
        ReflectionTestUtils.setField(routeDomainService, "routeSource", Code.ROUTE_SOURCE_COMPARE);
        ReflectionTestUtils.setField(routeDomainService, "loadTimeout", limit);

        assertThat(gatewayProperties.getRoutes()).hasSize(30);
        // 다르면 DomainException
        assertThat(routeDomainService.load().block(limit).getGrid()).hasSize(30);
    }
}
