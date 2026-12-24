package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.web.RequestAttributes;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * 추적 ID 필터: 모든 요청의 맨 앞에서 UUID 1개를 만들어 하위 요청 헤더·응답 헤더(trace_id)·로그에 같은 값이 남게 함.
 * - 밖에서 온 trace_id는 대소문자·개수와 관계없이 지움
 * - 응답 헤더는 응답을 확정하기 직전에 넣음 → 하위 서비스가 trace_id를 돌려줘도 게이트웨이 값 1개만 남음
 * - 요청 속성(접근 로그·전역 예외 처리기용)과 Reactor Context(common 호출용)에 둠. 전역 예외 처리기는 필터 바깥이라 Context가 보이지 않음
 */
@Component
public class TraceIdFilter implements WebFilter, Ordered {

    // 다른 모든 웹 필터(AccessLogFilter, CORS) 앞
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String traceId = UUID.randomUUID().toString();
        exchange.getAttributes().put(RequestAttributes.TRACE_ID, traceId);
        exchange.getResponse().beforeCommit(() -> Mono.fromRunnable(
                () -> exchange.getResponse().getHeaders().set(RequestAttributes.TRACE_ID_HEADER, traceId)));

        ServerHttpRequest request = exchange.getRequest().mutate()
                // 이름 비교는 대소문자를 가리지 않음 → TRACE_ID 같은 변형·중복도 모두 지워짐
                .headers(headers -> {
                    headers.remove(RequestAttributes.TRACE_ID_HEADER);
                    headers.set(RequestAttributes.TRACE_ID_HEADER, traceId);
                })
                .build();
        return chain.filter(exchange.mutate().request(request).build())
                .contextWrite(context -> context.put(RequestAttributes.TRACE_ID, traceId));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
