package com.tradegene.api_gateway.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
public class ApiReaderImpl implements ApiReader {

    private final ApiRepository apiRepository;

    @Override
    public Mono<Api> findByApiId(Long apiId) {
        return apiRepository.findById(apiId);
    }

    @Override
    public Flux<Api> findByCancelYn(String cancelYn) {
        return apiRepository.findByCancelYn(cancelYn);
    }
}
