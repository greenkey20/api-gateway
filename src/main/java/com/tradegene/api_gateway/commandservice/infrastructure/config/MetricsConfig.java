package com.tradegene.api_gateway.commandservice.infrastructure.config;

import io.micrometer.core.instrument.config.MeterFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 지표 설정. 라이브러리 지표(spring.cloud.gateway.requests)의 httpMethod 태그는 요청에 적힌 메서드 이름을 그대로 씀
 * → 이름마다 Prometheus 시계열이 늘지 않게 표준 메서드가 아니면 한 값으로 묶음.
 * Micrometer는 묶기 전의 이름도 메모리에 보관하므로(MeterRegistry.preFilterIdToMeterMap) 이름마다 작은 항목 1개는 남음.
 */
@Configuration
public class MetricsConfig {

    private static final String HTTP_METHOD_TAG = "httpMethod";

    // Spring의 http.server.requests가 표준이 아닌 메서드에 쓰는 값과 같음
    private static final String UNKNOWN = "UNKNOWN";

    @Bean
    public MeterFilter httpMethodTagFilter() {
        Set<String> standardMethods = Arrays.stream(HttpMethod.values()).map(HttpMethod::name).collect(Collectors.toUnmodifiableSet());
        return MeterFilter.replaceTagValues(HTTP_METHOD_TAG, method -> standardMethods.contains(method) ? method : UNKNOWN);
    }
}
