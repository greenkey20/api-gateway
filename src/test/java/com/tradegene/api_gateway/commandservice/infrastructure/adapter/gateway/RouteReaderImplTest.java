package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.cloud.gateway.config.GatewayProperties;

import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;

/** 설정 파일의 라우트를 비교할 값으로 옮기는 방법. */
class RouteReaderImplTest {

    private static RouteLoadDomainServiceOutput.Row read(Map<String, String> route) {
        MapConfigurationPropertySource source = new MapConfigurationPropertySource();
        route.forEach((key, value) -> source.put(GatewayProperties.PREFIX + ".routes[0]." + key, value));
        List<RouteLoadDomainServiceOutput.Row> rows =
                new RouteReaderImpl(new Binder(source).bind(GatewayProperties.PREFIX, GatewayProperties.class).get()).findAll();
        assertThat(rows).hasSize(1);
        return rows.get(0);
    }

    @Test
    @DisplayName("한 줄로 쓴 predicate와 filter는 적은 글자 그대로 옮김. 적은 순서를 지킴")
    void 한_줄_모양() {
        RouteLoadDomainServiceOutput.Row row = read(Map.of("id", "rule", "uri", "http://rule:8000",
                "predicates[0]", "Path=/app/rule/**", "predicates[1]", "Method=GET,POST",
                "filters[0]", "StripPrefix=2", "filters[1]", "PreserveHostHeader"));

        assertThat(row.getRouteId()).isEqualTo("rule");
        assertThat(row.getUri()).isEqualTo(URI.create("http://rule:8000"));
        assertThat(row.getPredicates()).containsExactly("Path=/app/rule/**", "Method=GET,POST");
        assertThat(row.getFilters()).containsExactly("StripPrefix=2", "PreserveHostHeader");
    }

    @Test
    @DisplayName("값에 이름을 붙여 쓴 predicate와 filter는 한 줄로 쓴 것과 다른 값이 됨")
    void 이름을_붙여_쓴_모양() {
        RouteLoadDomainServiceOutput.Row row = read(Map.of("id", "rule", "uri", "http://rule:8000",
                "predicates[0].name", "Path", "predicates[0].args.patterns", "/app/rule/**",
                "filters[0].name", "StripPrefix", "filters[0].args.parts", "2"));

        assertThat(row.getPredicates()).hasSize(1).doesNotContain("Path=/app/rule/**").first().asString()
                .contains("Path", "patterns", "/app/rule/**");
        assertThat(row.getFilters()).hasSize(1).doesNotContain("StripPrefix=2");
    }
}
