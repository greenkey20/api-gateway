package com.tradegene.api_gateway.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.commandservice.domain.model.Api;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ApiRepository extends R2dbcRepository<Api, Long> {

    Flux<Api> findByCancelYn(String cancelYn);

    /** 잠금 종류를 적지 않으면 조회까지 막는 ACCESS EXCLUSIVE가 됨 */
    @Modifying
    @Query("LOCK TABLE tagw.apis IN SHARE ROW EXCLUSIVE MODE")
    Mono<Void> lock();
}
