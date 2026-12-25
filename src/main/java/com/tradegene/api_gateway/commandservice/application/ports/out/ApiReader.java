package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.domain.model.Api;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** API 목록 조회. */
public interface ApiReader {

    /** 취소한 행도 찾음. 없으면 빈 Mono. */
    Mono<Api> findByApiId(Long apiId);

    Flux<Api> findByCancelYn(String cancelYn);
}
