package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.util.retry.Retry;

import java.time.Duration;

/**
 * 기동한 뒤 첫 적재. 실패하면 성공할 때까지 정한 간격으로 다시 하고 스스로 종료하지 않음 → DB나 잘못된 행을 고치면 재시작 없이 켜짐.
 * 기동을 붙잡지 않도록 끝나기를 기다리지 않음 (그동안 준비 상태 DOWN, 라우트 요청은 503).
 */
@Component
public class RouteLoadRunner implements ApplicationRunner, DisposableBean {

    private final RouteUseCase routeUseCase;

    private final Duration retryInterval;

    private final Disposable.Swap firstLoad = Disposables.swap();

    public RouteLoadRunner(RouteUseCase routeUseCase, @Value("${gateway.route.load-retry-interval}") Duration retryInterval) {
        this.routeUseCase = routeUseCase;
        this.retryInterval = retryInterval;
    }

    @Override
    public void run(ApplicationArguments args) {
        firstLoad.update(routeUseCase.reload()
                .retryWhen(Retry.fixedDelay(Long.MAX_VALUE, retryInterval))
                .subscribe());
    }

    @Override
    public void destroy() {
        firstLoad.dispose();
    }
}
