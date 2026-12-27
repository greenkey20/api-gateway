package com.tradegene.api_gateway.commandservice.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * CORS: 모든 경로에서 허용한 화면 주소(Origin)만 받음 (ADR-038). 그 밖의 주소는 사전 요청·실제 요청·웹소켓 연결 모두 403이고 하위로 가지 않음.
 * GET·POST, 모든 헤더, credentials 허용은 기존 MSA(starter)와 같음. Origin이 없는 요청(SDK·서버 호출)은 이 필터가 막지 않음.
 * - 허용 주소 = gateway.cors.allowed-origins (쉼표 목록, 프로토콜·호스트·포트까지 정확히 일치). 비워 두면 허용할 화면이 없다는 뜻
 * - 설정이 없거나 주소 모양이 아니면(* 포함) 기동 실패
 * 하위 서비스가 붙인 CORS 헤더와의 중복은 default-filters의 DedupeResponseHeader로 없앰 (application*.properties).
 */
@Configuration
public class CorsConfig {

    private static final String TRACE_ID_HEADER = "trace_id";

    private static final Pattern ORIGIN = Pattern.compile("https?://[^\\s/*?#@,]+");

    @Value("${gateway.cors.allowed-origins}")
    private String allowedOrigins;

    /** 순서를 적지 않으면 맨 뒤와 같음 → 관리 API 인증(AdminAuthenticationFilter, 맨 뒤)보다 먼저 봐야 토큰 없는 사전 요청이 401이 되지 않음 */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE - 1)
    public CorsWebFilter corsWebFilter() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(_allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST"));
        config.addAllowedHeader(CorsConfiguration.ALL);
        config.setAllowCredentials(true);
        // 화면 코드가 응답의 trace_id를 읽을 수 있게 함
        config.setExposedHeaders(List.of(TRACE_ID_HEADER));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsWebFilter(source);
    }

    private List<String> _allowedOrigins() {
        if (allowedOrigins.isBlank()) {
            return List.of();
        }
        List<String> origins = Arrays.stream(allowedOrigins.split(",", -1)).map(String::strip).toList();
        origins.forEach(origin -> {
            if (!ORIGIN.matcher(origin).matches()) {
                throw new IllegalStateException("gateway.cors.allowed-origins에 화면 주소(http://호스트:포트)가 아닌 값이 있음");
            }
        });
        return origins;
    }
}
