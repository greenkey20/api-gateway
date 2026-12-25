package com.tradegene.api_gateway.support;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.RouteToRequestUrlFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/**
 * 라우트의 주소(http://<서비스>:8000)를 테스트 서버 주소로 바꿈. 라우트 자체는 실제와 같은 값으로 둘 수 있음.
 * 정해 두지 않은 서비스는 바꾸지 않음 → 외부 연결 감시가 막음. 지나간 요청의 라우트 id도 기록함.
 */
public final class MockServiceAddressFilter implements GlobalFilter, Ordered {

    private final Map<String, Integer> ports = new ConcurrentHashMap<>();

    private final Queue<String> routeIds = new ConcurrentLinkedQueue<>();

    public MockServiceAddressFilter service(String serviceName, int port) {
        ports.put(serviceName, port);
        return this;
    }

    public List<String> routeIds() {
        return List.copyOf(routeIds);
    }

    public void clear() {
        routeIds.clear();
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        Route route = exchange.getRequiredAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        routeIds.add(route.getId());
        URI url = exchange.getRequiredAttribute(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR);
        Integer port = url.getPort() == 8000 ? ports.get(url.getHost()) : null;
        if (port != null) {
            exchange.getAttributes().put(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR,
                    URI.create(url.toString().replaceFirst("//" + url.getHost() + ":8000", "//127.0.0.1:" + port)));
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return RouteToRequestUrlFilter.ROUTE_TO_URL_FILTER_ORDER + 1;
    }
}
