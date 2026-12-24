package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * 라우트 요청 전체 시간 제한: 인증 시작부터 응답 본문을 다 보낼 때까지 잼.
 * 게이트웨이 response-timeout은 응답 헤더가 올 때까지만 재므로 쓰지 않음.
 * 시간이 지나면 하위 호출을 취소함(하위 연결 정리). 응답을 보내기 전이면 504·1006, 이미 보내기 시작했으면 상태를 바꿀 수 없어 연결을 끊음.
 * 취소해도 하위 서비스는 이미 받은 요청을 계속 처리할 수 있음 → 504는 "처리 여부를 모름".
 */
@Component
public class RouteDeadlineFilter implements GlobalFilter, Ordered {

    // 인증(JwtAuthenticationFilter, +10) 앞 → 인증에 걸린 시간도 제한에 들어감
    private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 5;

    private final Duration timeout;

    // lombok @RequiredArgsConstructor는 @Value를 생성자로 옮기지 않아 생성자를 직접 씀
    public RouteDeadlineFilter(@Value("${gateway.route.timeout}") Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(exchange)
                .timeout(timeout, Mono.error(() -> new DomainException(ErrorInfo.ERROR_1006)));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
