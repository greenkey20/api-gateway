package com.tradegene.api_gateway.commandservice.application.service;

import com.tradegene.api_gateway.commandservice.application.dto.RouteReloadProducerDto;
import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.application.ports.out.RouteProducer;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.service.RouteDomainService;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 라우트 적재를 하나씩 차례로 실행함. 적재 중에 여러 번 불러도 기다리는 적재는 1개뿐임. 조회, 검증, 메모리 목록 교체는 RouteDomainService가 함.
 * 결과는 전용 logger(route-load)로 남김 → LOG_LEVEL이 ERROR여도 적재한 개수가 보임.
 */
@Slf4j(topic = "route-load")
@Service
@RequiredArgsConstructor
public class RouteService implements RouteUseCase {

    private static final String RELOAD_METRIC = "api-gateway.route-reload";

    private final RouteDomainService routeDomainService;
    private final RouteProducer routeProducer;
    private final MeterRegistry meterRegistry;

    // 가장 최근에 줄을 선 적재의 끝. 다음 적재는 이것을 기다린 뒤 시작함
    private final AtomicReference<Mono<Void>> lastReload = new AtomicReference<>(Mono.empty());

    // 줄을 섰지만 아직 시작하지 않은 적재. 없으면 null
    private final AtomicReference<Mono<Void>> waitingReload = new AtomicReference<>();

    // 바로 앞 적재의 결과. 아직 없거나 실패했으면 null → 다음 성공은 로그를 남김
    private final AtomicReference<RouteLoadDomainServiceOutput> lastOutput = new AtomicReference<>();

    @Value("${gateway.route.source}")
    private String routeSource;

    @Value("${gateway.route.reload-timeout}")
    private Duration reloadTimeout;

    @Override
    public Mono<Void> reload() {
        if (Code.ROUTE_SOURCE_PROPERTIES.equals(routeSource)) {
            return Mono.empty();
        }
        return Mono.defer(() -> {
            Sinks.Empty<Void> result = Sinks.empty();
            Mono<Void> reload = result.asMono();
            // 기다리는 적재는 DB를 아직 읽지 않았으므로 지금 저장된 값도 읽음 → 줄을 하나 더 서지 않고 그 결과를 함께 받음
            Mono<Void> waiting = waitingReload.compareAndExchange(null, reload);
            if (waiting != null) {
                return waiting;
            }
            Mono<Void> previous = lastReload.getAndSet(reload.onErrorComplete());
            // 부른 쪽의 구독과 나눠서 실행함: 부른 쪽이 취소했을 때 교체 중인 적재와 다음 적재가 겹치지 않음
            previous.then(Mono.defer(this::_load))
                    .subscribe(null, result::tryEmitError, result::tryEmitEmpty);
            return reload;
        });
    }

    @Override
    public Mono<Void> reloadAll() {
        if (!Code.ROUTE_SOURCE_DATABASE.equals(routeSource)) {
            return reload();
        }
        /* =================================================================
         * 신호 발행
         * ================================================================= */
        RouteReloadProducerDto producerDto = _setReloadProducerDto();
        return routeProducer.pubRouteReload(producerDto).then(reload());
    }

    private Mono<Void> _load() {
        // DB를 읽기 전에 비움 → 이 뒤에 부른 쪽은 이 적재에 합치지 않고 새로 줄을 섬
        waitingReload.set(null);

        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        return routeDomainService.load()
                // 줄에서 기다린 시간은 빼고 시작한 때부터 잼
                .timeout(reloadTimeout, Mono.error(() -> new DomainException(ErrorInfo.ERROR_1008, "적재 전체 제한 시간을 넘김")))
                .doOnNext(this::_recordSuccess)
                .doOnError(this::_recordFailure)
                .then();
    }

    /** 주기마다 같은 줄이 쌓이지 않게, 처음이거나 목록이 바뀌었거나 앞 적재가 실패했을 때만 로그를 남김 */
    private void _recordSuccess(RouteLoadDomainServiceOutput output) {
        _count("success");
        if (output.equals(lastOutput.getAndSet(output))) {
            return;
        }
        if (Code.ROUTE_SOURCE_COMPARE.equals(routeSource)) {
            log.info("라우트 비교 완료 count={} 설정 파일과 같음", output.getGrid().size());
            return;
        }
        log.info("라우트 적재 완료 count={}", output.getGrid().size());
    }

    /** DB 장애와 잘못된 행은 되풀이될 수 있어 한 줄만 남기고, 예상하지 못한 오류만 스택을 남김 */
    private void _recordFailure(Throwable ex) {
        _count("failure");
        lastOutput.set(null);
        String message = Code.ROUTE_SOURCE_COMPARE.equals(routeSource) ? "라우트 비교 실패, 설정 파일의 라우트로 처리 중" : "라우트 적재 실패, 이전 목록 유지";
        if (ex instanceof DomainException) {
            log.error("{} 사유={}", message, ex.getMessage());
        } else if (ex instanceof DataAccessException || ex instanceof TimeoutException) {
            log.error("{} DB 오류={}", message, NestedExceptionUtils.getMostSpecificCause(ex).toString());
        } else {
            log.error(message, ex);
        }
    }

    /** 받는 쪽이 DB를 모두 다시 읽으므로 담을 값이 없음 */
    private RouteReloadProducerDto _setReloadProducerDto() {
        return new RouteReloadProducerDto();
    }

    private void _count(String result) {
        Counter.builder(RELOAD_METRIC)
                .description("라우트를 적재한 횟수")
                .tag("result", result)
                .register(meterRegistry)
                .increment();
    }
}
