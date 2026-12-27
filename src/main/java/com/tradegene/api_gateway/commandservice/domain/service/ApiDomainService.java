package com.tradegene.api_gateway.commandservice.domain.service;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.*;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.utils.CommonUtil;
import com.tradegene.api_gateway.utils.MapperUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * API 목록(tagw.apis)의 등록, 수정, 취소. 라우트로 적재할 수 있는 행만 저장함 (ADR-036, ADR-039).
 * - 형식과 겹침은 적재할 때와 같은 검사(RouteDomainService)를 씀 → 저장한 행 때문에 적재가 거절되지 않게 함
 * - 표를 잠근 뒤에 조회함: 겹쳐 온 요청이 서로의 저장을 보지 못한 채 함께 저장되는 것을 막음. 잠금은 트랜잭션이 끝나면 풀림
 *   → 부르는 쪽(ApiService)이 트랜잭션을 열어야 함
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiDomainService {

    // tagw.apis의 칸 길이
    private static final int MAX_NAME_LENGTH = 200;

    private static final int MAX_PATH_LENGTH = 255;

    private final ApiReader apiReader;
    private final ApiStore apiStore;
    private final RouteDomainService routeDomainService;

    public Mono<ApiRegisterDomainServiceOutput> register(ApiRegisterDomainServiceInput input) {
        // 입력값 검증에서 던진 예외도 오류 신호가 되게 defer 안에서 부름 (아래 메서드도 같음)
        return Mono.defer(() -> {
            /* =================================================================
             * 1. 입력값 검증
             * ================================================================= */
            _checkRegisterInput(input);
            Api api = _setRegisterApi(input);
            _checkFormat(api);

            /* =================================================================
             * 2. 잠금, 선조회
             * ================================================================= */
            return apiStore.lock()
                    .then(Mono.defer(this::_findActiveApis))
                    /* =================================================================
                     * 3. 거래정합성 검증
                     * ================================================================= */
                    .doOnNext(activeApis -> _validConflict(api, activeApis))
                    /* =================================================================
                     * 4. 컴포넌트 호출 (저장)
                     * ================================================================= */
                    .flatMap(activeApis -> apiStore.save(api))
                    /* =================================================================
                     * 5. 출력값 조립
                     * ================================================================= */
                    .map(this::_setRegisterDomainServiceOutput);
        });
    }

    public Mono<ApiModifyDomainServiceOutput> modify(ApiModifyDomainServiceInput input) {
        return Mono.defer(() -> {
            /* =================================================================
             * 1. 입력값 검증
             * ================================================================= */
            _checkModifyInput(input);
            Api changed = MapperUtil.copyProperties(input, Api.class);
            _checkFormat(changed);

            /* =================================================================
             * 2. 잠금, 선조회
             * ================================================================= */
            return apiStore.lock()
                    .then(Mono.defer(() -> _findApi(input.getApiId())))
                    .flatMap(api -> _findActiveApis()
                            /* =================================================================
                             * 3. 거래정합성 검증
                             * ================================================================= */
                            .doOnNext(activeApis -> _validModify(api, changed, activeApis))
                            /* =================================================================
                             * 4. 컴포넌트 호출 (저장)
                             * ================================================================= */
                            .flatMap(activeApis -> apiStore.save(_setModifyApi(input, api))))
                    /* =================================================================
                     * 5. 출력값 조립
                     * ================================================================= */
                    .map(this::_setModifyDomainServiceOutput);
        });
    }

    public Mono<ApiCancelDomainServiceOutput> cancel(ApiCancelDomainServiceInput input) {
        return Mono.defer(() -> {
            /* =================================================================
             * 1. 입력값 검증
             * ================================================================= */
            _checkCancelInput(input);

            /* =================================================================
             * 2. 잠금, 선조회
             * ================================================================= */
            return apiStore.lock()
                    .then(Mono.defer(() -> _findApi(input.getApiId())))
                    .flatMap(api -> _findActiveApis()
                            /* =================================================================
                             * 3. 거래정합성 검증
                             * ================================================================= */
                            .doOnNext(activeApis -> _validCancel(api, activeApis))
                            /* =================================================================
                             * 4. 컴포넌트 호출 (저장)
                             * ================================================================= */
                            .flatMap(activeApis -> apiStore.save(_setCancelApi(api))))
                    /* =================================================================
                     * 5. 출력값 조립
                     * ================================================================= */
                    .map(this::_setCancelDomainServiceOutput);
        });
    }

    private Mono<Api> _findApi(Long apiId) {
        return apiReader.findByApiId(apiId)
                .switchIfEmpty(Mono.error(() -> new DomainException(ErrorInfo.ERROR_0002, "등록되지 않은 API")));
    }

    private Mono<List<Api>> _findActiveApis() {
        return apiReader.findByCancelYn(Code.NO).collectList();
    }

    private void _checkRegisterInput(ApiRegisterDomainServiceInput input) {
        _checkRequired(input.getApiIdentification(), "라우트 식별자");
        _checkRequired(input.getApiName(), "라우트 이름");
        _checkRequired(input.getHttpMethod(), "HTTP 메서드");
        _checkRequired(input.getRequestPath(), "요청 경로");
        _checkRequired(input.getServiceName(), "서비스 이름");
    }

    private void _checkModifyInput(ApiModifyDomainServiceInput input) {
        _checkApiId(input.getApiId());
        _checkRequired(input.getApiIdentification(), "라우트 식별자");
        _checkRequired(input.getApiName(), "라우트 이름");
        _checkRequired(input.getHttpMethod(), "HTTP 메서드");
        _checkRequired(input.getRequestPath(), "요청 경로");
        _checkRequired(input.getServiceName(), "서비스 이름");
    }

    private void _checkCancelInput(ApiCancelDomainServiceInput input) {
        _checkApiId(input.getApiId());
    }

    private void _checkApiId(Long apiId) {
        if (CommonUtil.isNullOrZero(apiId)) {
            throw new DomainException(ErrorInfo.ERROR_0001, "라우트 번호");
        }
    }

    private void _checkRequired(String value, String name) {
        if (CommonUtil.isNullOrBlank(value)) {
            throw new DomainException(ErrorInfo.ERROR_0001, name);
        }
    }

    /** 다른 행을 보지 않고 알 수 있는 형식 오류 */
    private void _checkFormat(Api api) {
        String violation = routeDomainService.findFormatViolation(api);
        if (violation != null) {
            throw new DomainException(ErrorInfo.ERROR_0003, violation);
        }
        if (api.getApiName().length() > MAX_NAME_LENGTH) {
            throw new DomainException(ErrorInfo.ERROR_0003, "api_name이 " + MAX_NAME_LENGTH + "자를 넘음");
        }
        if (api.getRequestPath().length() > MAX_PATH_LENGTH) {
            throw new DomainException(ErrorInfo.ERROR_0003, "request_path가 " + MAX_PATH_LENGTH + "자를 넘음");
        }
    }

    private void _validModify(Api api, Api changed, List<Api> activeApis) {
        _validNotCancelled(api);
        _validConflict(changed, activeApis);
    }

    private void _validCancel(Api api, List<Api> activeApis) {
        _validNotCancelled(api);
        // 활성 행이 없으면 적재가 거절되어, 취소한 라우트가 메모리의 목록에 남아 계속 열림
        if (activeApis.size() == 1) {
            throw new DomainException(ErrorInfo.ERROR_0002, "마지막 API는 취소할 수 없음");
        }
    }

    private void _validNotCancelled(Api api) {
        if (Code.YES.equals(api.getCancelYn())) {
            throw new DomainException(ErrorInfo.ERROR_0002, "이미 취소된 API");
        }
    }

    /** 자신을 뺀 활성 행과 함께 둘 수 없으면 거절함 */
    private void _validConflict(Api api, List<Api> activeApis) {
        List<Api> others = activeApis.stream().filter(other -> !other.getApiId().equals(api.getApiId())).toList();
        String violation = routeDomainService.findConflictViolation(api, others);
        if (violation != null) {
            throw new DomainException(ErrorInfo.ERROR_0002, "이미 등록된 API - " + violation);
        }
    }

    private Api _setRegisterApi(ApiRegisterDomainServiceInput input) {
        Api api = MapperUtil.copyProperties(input, Api.class);
        api.setCancelYn(Code.NO);
        return api;
    }

    /** 조회한 엔티티에 덮어씀 → 입력에 없는 칸(cancelYn, 등록/수정 기록)은 그대로 남음 */
    private Api _setModifyApi(ApiModifyDomainServiceInput input, Api api) {
        MapperUtil.copyProperties(input, api);
        return api;
    }

    private Api _setCancelApi(Api api) {
        api.setCancelYn(Code.YES);
        return api;
    }

    private ApiRegisterDomainServiceOutput _setRegisterDomainServiceOutput(Api api) {
        return MapperUtil.copyProperties(api, ApiRegisterDomainServiceOutput.class);
    }

    private ApiModifyDomainServiceOutput _setModifyDomainServiceOutput(Api api) {
        return MapperUtil.copyProperties(api, ApiModifyDomainServiceOutput.class);
    }

    private ApiCancelDomainServiceOutput _setCancelDomainServiceOutput(Api api) {
        return MapperUtil.copyProperties(api, ApiCancelDomainServiceOutput.class);
    }
}
