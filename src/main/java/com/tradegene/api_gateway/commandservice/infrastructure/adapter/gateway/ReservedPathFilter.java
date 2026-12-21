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
 * 예약 경로 전달 금지: 게이트웨이 자신이 처리하는 앞부분으로 온 요청은 라우트가 맞더라도 하위 서비스로 넘기지 않고 404·1003으로 거절함.
 * 게이트웨이 자신의 처리기(관리 화면·관리 API·actuator)가 받는 요청은 라우트를 거치지 않으므로 이 필터에 오지 않음.
 * 판정 기준 = 게이트웨이 Path 술어와 같은 경로 조각 값(PathSegment.valueToMatch: 조각마다 퍼센트 디코딩하고 경로 매개변수 ;… 를 뗀 값)
 * - 비어 있지 않은 첫 조각을 대소문자 무시로 비교 (%61pi·//api·/API·/api;x=1 거절, 조각 단위라 /apix는 통과)
 * - 점 조각(. 또는 ..)이 어디든 하나라도 있으면 거절: 하위 서비스가 경로를 정규화하면 예약 경로로 바뀔 수 있어 판정하지 않고 막음 (fail closed)
 * - 디코딩하면 / 또는 \ 가 들어가는 조각(%2F·%5C)이 어디든 하나라도 있으면 거절: 하위 서비스가 디코딩한 뒤 나누면 조각 경계가 달라져 예약 경로가 될 수 있음 (fail closed)
 * 문자열 비교만 하므로 이벤트 루프를 막지 않음. 모든 GlobalFilter 중 가장 먼저 실행함 (하위 호출 준비 전에 거절).
 */
@Component
public class ReservedPathFilter implements GlobalFilter, Ordered {

    // 게이트웨이 예약 경로 앞부분 (ADR-008 4절): admin = 관리 화면, api = 관리 API, metrics = 지표·헬스
    private static final Set<String> RESERVED_FIRST_SEGMENTS = Set.of("admin", "api", "metrics");

    private static final Set<String> DOT_SEGMENTS = Set.of(".", "..");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return Mono.defer(() -> {
            // pathWithinApplication = 애플리케이션 contextPath를 뺀 경로 → 앞에 붙는 prefix와 관계없이 같은 기준으로 판정함
            PathContainer path = exchange.getRequest().getPath().pathWithinApplication();
            if (_isReserved(path)) {
                return Mono.error(new DomainException(ErrorInfo.ERROR_1003));
            }
            return chain.filter(exchange);
        });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    // 비어 있지 않은 첫 조각이 예약어이거나, 점 조각·구분자(/·\)가 든 조각이 하나라도 있으면 true
    private boolean _isReserved(PathContainer path) {
        String firstSegment = null;
        for (PathContainer.Element element : path.elements()) {
            if (!(element instanceof PathContainer.PathSegment segment)) {
                continue;
            }
            String value = segment.valueToMatch();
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
