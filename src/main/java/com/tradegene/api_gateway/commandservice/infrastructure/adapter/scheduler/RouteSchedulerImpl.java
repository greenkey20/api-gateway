package com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** 신호를 놓쳤거나 DB를 직접 고쳤을 때도 라우트가 맞춰지게 주기마다 다시 적재함. */
@Component
@RequiredArgsConstructor
public class RouteSchedulerImpl {

    private final RouteUseCase routeUseCase;

    /* =================================================================
     * 라우트 재적재
     *  - 30초마다
     * ================================================================= */
    /** 결과는 RouteUseCase가 로그로 남기므로 오류를 여기서 끝냄 (넘기면 Spring이 한 번 더 남김) */
    @Scheduled(cron = "0/30 * * * * *", zone = "Asia/Seoul")
    public Mono<Void> reloadRoute() {
        return routeUseCase.reload().onErrorComplete();
    }
}
