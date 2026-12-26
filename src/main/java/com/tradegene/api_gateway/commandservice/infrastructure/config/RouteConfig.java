package com.tradegene.api_gateway.commandservice.infrastructure.config;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.config.PropertiesRouteDefinitionLocator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.WebHandler;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

/** 라우트 목록의 원천(gateway.route.source)과, 맞는 라우트가 없는 요청의 응답. */
@Configuration
public class RouteConfig {

    // 컨트롤러 0, 라우트 1(RoutePredicateHandlerMapping) 다음 → 맞는 라우트가 없을 때만 불림
    private static final int AFTER_ROUTES = 2;

    private static final Set<String> ROUTE_SOURCES =
            Set.of(Code.ROUTE_SOURCE_PROPERTIES, Code.ROUTE_SOURCE_COMPARE, Code.ROUTE_SOURCE_DATABASE);

    @Value("${gateway.route.source}")
    private String routeSource;

    /** 정한 세 값이 아니면 다른 값으로 대신하지 않고 기동 실패 */
    @PostConstruct
    void checkRouteSource() {
        if (!ROUTE_SOURCES.contains(routeSource)) {
            throw new IllegalStateException("gateway.route.source 설정은 properties, compare, database 중 하나여야 함");
        }
    }

    /** 이 빈이 있어 라이브러리는 설정 파일용 빈을 따로 만들지 않음. DB 목록을 쓸 때는 설정 파일의 라우트를 넘기지 않음. */
    @Bean
    public PropertiesRouteDefinitionLocator propertiesRouteDefinitionLocator(GatewayProperties gatewayProperties) {
        return new PropertiesRouteDefinitionLocator(
                Code.ROUTE_SOURCE_DATABASE.equals(routeSource) ? new GatewayProperties() : gatewayProperties);
    }

    /** 맞는 라우트가 없는 /app/** 요청: 아직 적재하지 못했으면 503·1008, 적재했으면 등록하지 않은 경로이므로 404·1003. */
    @Bean
    public SimpleUrlHandlerMapping unmatchedRouteHandlerMapping(RouteCacheStore routeCacheStore) {
        WebHandler handler = exchange -> Mono.error(routeCacheStore.isLoaded()
                ? new ResponseStatusException(HttpStatus.NOT_FOUND)
                : new DomainException(ErrorInfo.ERROR_1008));
        return new SimpleUrlHandlerMapping(Map.of("/app/**", handler), AFTER_ROUTES);
    }
}
