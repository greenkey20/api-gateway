package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.application.dto.RouteReloadProducerDto;
import reactor.core.publisher.Mono;

/** 라우트가 바뀌었다는 신호 발행. */
public interface RouteProducer {

    /** 보내지 못해도 오류로 끝나지 않음 (로그와 지표만 남김) */
    Mono<Void> pubRouteReload(RouteReloadProducerDto input);
}
