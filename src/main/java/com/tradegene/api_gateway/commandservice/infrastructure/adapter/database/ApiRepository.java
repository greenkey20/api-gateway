package com.tradegene.api_gateway.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.commandservice.domain.model.Api;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;

public interface ApiRepository extends R2dbcRepository<Api, Long> {

    Flux<Api> findByCancelYn(String cancelYn);
}
