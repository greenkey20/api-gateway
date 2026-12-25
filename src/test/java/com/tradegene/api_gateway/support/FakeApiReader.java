package com.tradegene.api_gateway.support;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.domain.model.Api;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * DB 대신 쓰는 API 목록. 조회할 때마다(구독할 때) 정해 둔 응답을 돌려줌 → 성공·오류·지연을 만들 수 있음.
 * 테스트 설정에서 @Primary 빈으로 등록해 ApiReaderImpl 대신 쓰이게 함.
 */
public final class FakeApiReader implements ApiReader {

    private final AtomicReference<Supplier<Flux<Api>>> answer = new AtomicReference<>();

    public FakeApiReader(List<Api> apis) {
        returns(apis);
    }

    public void returns(List<Api> apis) {
        answers(() -> Flux.fromIterable(apis));
    }

    public void fails(Throwable error) {
        answers(() -> Flux.error(error));
    }

    public void answers(Supplier<Flux<Api>> supplier) {
        answer.set(supplier);
    }

    @Override
    public Mono<Api> findByApiId(Long apiId) {
        return Mono.error(new UnsupportedOperationException());
    }

    @Override
    public Flux<Api> findByCancelYn(String cancelYn) {
        return "N".equals(cancelYn) ? Flux.defer(answer.get()) : Flux.error(new IllegalArgumentException(cancelYn));
    }

    /** 서비스 단위 행. */
    public static Api serviceRow(long apiId, String serviceName) {
        return row(apiId, "ALL", "/app/" + serviceName + "/**", serviceName);
    }

    public static Api row(long apiId, String httpMethod, String requestPath, String serviceName) {
        Api api = new Api();
        api.setApiId(apiId);
        api.setApiIdentification("API%07d".formatted(apiId));
        api.setApiName("테스트");
        api.setHttpMethod(httpMethod);
        api.setRequestPath(requestPath);
        api.setServiceName(serviceName);
        api.setCancelYn("N");
        return api;
    }
}
