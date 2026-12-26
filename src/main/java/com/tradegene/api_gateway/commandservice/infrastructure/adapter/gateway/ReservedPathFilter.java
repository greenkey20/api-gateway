package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Set;

/**
 * 예약 경로(/admin·/api·/metrics)로 온 요청은 라우트가 맞더라도 하위 서비스로 넘기지 않고 404·1003으로 거절함.
 * 판정 = 게이트웨이 Path 술어와 같은 경로 조각 값(PathSegment.valueToMatch), 점 조각·디코딩하면 /·\ 가 되는 조각도 거절.
 * 이유·조건별 우회 예: ADR-024
 */
@Component
public class ReservedPathFilter implements GlobalFilter, Ordered {

    // 게이트웨이 예약 경로 앞부분 (ADR-008 4절): admin = 관리 화면, api = 관리 API, metrics = 지표·헬스
    private static final Set<String> RESERVED_FIRST_SEGMENTS = Set.of("admin", "api", "metrics");

    private static final Set<String> DOT_SEGMENTS = Set.of(".", "..");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // pathWithinApplication = 애플리케이션 contextPath를 뺀 경로 → 앞에 붙는 prefix와 관계없이 같은 기준으로 판정함
        PathContainer path = exchange.getRequest().getPath().pathWithinApplication();
        if (_isReserved(path)) {
            return Mono.error(new DomainException(ErrorInfo.ERROR_1003));
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /** 비어 있지 않은 첫 조각이 예약어이거나, 점 조각·구분자(/·\)가 든 조각이 하나라도 있으면 true */
    private boolean _isReserved(PathContainer path) {
        String firstSegment = null;
        for (PathContainer.Element element : path.elements()) {
            if (!(element instanceof PathContainer.PathSegment)) {
                continue;
            }
            String value = ((PathContainer.PathSegment) element).valueToMatch();
            if (DOT_SEGMENTS.contains(value) || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
                return true;
            }
            if (firstSegment == null && !value.isEmpty()) {
                firstSegment = value.toLowerCase(Locale.ROOT);
            }
        }
        return firstSegment != null && RESERVED_FIRST_SEGMENTS.contains(firstSegment);
    }
}
