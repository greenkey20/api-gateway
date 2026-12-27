package com.tradegene.api_gateway.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
public class ApiStoreImpl implements ApiStore {

    private final ApiRepository apiRepository;

    @Override
    public Mono<Void> lock() {
        return apiRepository.lock();
    }

    @Override
    public Mono<Api> save(Api api) {
        return apiRepository.save(api);
    }
}
