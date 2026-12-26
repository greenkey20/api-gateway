package com.tradegene.api_gateway.commandservice.application.service;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.service.RouteDomainService;
import com.tradegene.api_gateway.exception.DomainException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 라우트 적재를 하나씩 차례로 실행함. 조회, 검증, 메모리 목록 교체는 RouteDomainService가 함.
 * 결과는 전용 logger(route-load)로 남김 → LOG_LEVEL이 ERROR여도 적재한 개수가 보임.
 */
@Slf4j(topic = "route-load")
@Service
@RequiredArgsConstructor
public class RouteService implements RouteUseCase {

    private final RouteDomainService routeDomainService;

    // 가장 최근에 부른 적재의 끝. 다음 적재는 이것을 기다린 뒤 시작함
    private final AtomicReference<Mono<Void>> lastReload = new AtomicReference<>(Mono.empty());

    @Value("${gateway.route.source}")
    private String routeSource;

    @Override
    public Mono<Void> reload() {
        if (Code.ROUTE_SOURCE_PROPERTIES.equals(routeSource)) {
            return Mono.empty();
        }
        return Mono.defer(() -> {
            Sinks.Empty<Void> result = Sinks.empty();
            Mono<Void> previous = lastReload.getAndSet(result.asMono().onErrorComplete());
            // 부른 쪽의 구독과 나눠서 실행함: 부른 쪽이 취소했을 때 교체 중인 적재와 다음 적재가 겹치지 않음
            previous.then(Mono.defer(this::_load))
                    .subscribe(null, result::tryEmitError, result::tryEmitEmpty);
            return result.asMono();
        });
    }

    private Mono<Void> _load() {
        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        return routeDomainService.load()
                .doOnNext(this::_logSuccess)
                .doOnError(this::_logFailure)
                .then();
    }

    private void _logSuccess(RouteLoadDomainServiceOutput output) {
        if (Code.ROUTE_SOURCE_COMPARE.equals(routeSource)) {
            log.info("라우트 비교 완료 count={} 설정 파일과 같음", output.getGrid().size());
            return;
        }
        log.info("라우트 적재 완료 count={}", output.getGrid().size());
    }

    /** DB 장애와 잘못된 행은 되풀이될 수 있어 한 줄만 남기고, 예상하지 못한 오류만 스택을 남김 */
    private void _logFailure(Throwable ex) {
        String message = Code.ROUTE_SOURCE_COMPARE.equals(routeSource) ? "라우트 비교 실패, 설정 파일의 라우트로 처리 중" : "라우트 적재 실패, 이전 목록 유지";
        if (ex instanceof DomainException) {
            log.error("{} 사유={}", message, ex.getMessage());
        } else if (ex instanceof DataAccessException || ex instanceof TimeoutException) {
            log.error("{} DB 오류={}", message, NestedExceptionUtils.getMostSpecificCause(ex).toString());
        } else {
            log.error(message, ex);
        }
    }
}
