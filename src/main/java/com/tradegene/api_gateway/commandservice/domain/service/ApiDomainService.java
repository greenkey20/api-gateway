package com.tradegene.api_gateway.commandservice.domain.service;

import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderOutput;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiQueryReader;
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
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;

/**
 * API 목록(tagw.apis)의 등록, 수정, 취소, 조회. 라우트로 적재할 수 있는 행만 저장함 (ADR-036, ADR-039).
 * - 형식과 겹침은 적재할 때와 같은 검사(RouteDomainService)를 씀 → 저장한 행 때문에 적재가 거절되지 않게 함
 * - 저장할 때는 표를 잠근 뒤에 조회함: 겹쳐 온 요청이 서로의 저장을 보지 못한 채 함께 저장되는 것을 막음. 잠금은 트랜잭션이 끝나면 풀림
 *   → 부르는 쪽(ApiService)이 트랜잭션을 열어야 함
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiDomainService {

    private final ApiReader apiReader;
    private final ApiQueryReader apiQueryReader;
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
                    .doOnNext(activeApis -> _validRegister(api, activeApis))
                    /* =================================================================
                     * 4. 컴포넌트 호출 (저장)
                     * ================================================================= */
                    .flatMap(activeApis -> apiStore.save(api))
                    /* =================================================================
                     * 5. 출력값 조립
                     * ================================================================= */
                    .map(this::_setRegisterOutput);
        });
    }

    public Mono<ApiModifyDomainServiceOutput> modify(ApiModifyDomainServiceInput input) {
        return Mono.defer(() -> {
            /* =================================================================
             * 1. 입력값 검증
             * ================================================================= */
            _checkModifyInput(input);
            Api changed = _setModifyApi(input, new Api());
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
                            .flatMap(activeApis -> {
                                Api modifiedApi = _setModifyApi(input, api);
                                return apiStore.save(modifiedApi);
                            }))
                    /* =================================================================
                     * 5. 출력값 조립
                     * ================================================================= */
                    .map(this::_setModifyOutput);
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
                            .flatMap(activeApis -> {
                                Api cancelledApi = _setCancelApi(api);
                                return apiStore.save(cancelledApi);
                            }))
                    /* =================================================================
                     * 5. 출력값 조립
                     * ================================================================= */
                    .map(this::_setCancelOutput);
        });
    }

    public Mono<ApiScrollDomainServiceOutput> scroll(ApiScrollDomainServiceInput input) {
        return Mono.defer(() -> {
            /* =================================================================
             * 1. 입력값 검증
             * ================================================================= */
            _checkScrollInput(input);

            /* =================================================================
             * 2. 컴포넌트 호출
             * ================================================================= */
            ApiScrollQueryReaderInput queryInput = _setScrollQueryInput(input);
            return apiQueryReader.scroll(queryInput)
                    /* =================================================================
                     * 3. 출력값 조립
                     * ================================================================= */
                    .map(this::_setScrollOutput);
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
        if (CommonUtil.isNullOrBlank(input.getApiIdentification())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "라우트 식별자");
        }
        if (CommonUtil.isNullOrBlank(input.getApiName())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "라우트 이름");
        }
        if (CommonUtil.isNullOrBlank(input.getHttpMethod())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "HTTP 메서드");
        }
        if (CommonUtil.isNullOrBlank(input.getRequestPath())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "요청 경로");
        }
        if (CommonUtil.isNullOrBlank(input.getServiceName())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "서비스 이름");
        }
    }

    private void _checkModifyInput(ApiModifyDomainServiceInput input) {
        if (CommonUtil.isNullOrZero(input.getApiId())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "라우트 번호");
        }
        if (CommonUtil.isNullOrBlank(input.getApiIdentification())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "라우트 식별자");
        }
        if (CommonUtil.isNullOrBlank(input.getApiName())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "라우트 이름");
        }
        if (CommonUtil.isNullOrBlank(input.getHttpMethod())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "HTTP 메서드");
        }
        if (CommonUtil.isNullOrBlank(input.getRequestPath())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "요청 경로");
        }
        if (CommonUtil.isNullOrBlank(input.getServiceName())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "서비스 이름");
        }
    }

    private void _checkCancelInput(ApiCancelDomainServiceInput input) {
        if (CommonUtil.isNullOrZero(input.getApiId())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "라우트 번호");
        }
    }

    private void _checkScrollInput(ApiScrollDomainServiceInput input) {
        if (input.getPageSize() == 0) {
            throw new DomainException(ErrorInfo.ERROR_0001, "페이지사이즈");
        }
    }

    /** 다른 행을 보지 않고 알 수 있는 형식 오류 */
    private void _checkFormat(Api api) {
        String violation = routeDomainService.findFormatViolation(api);
        if (violation != null) {
            throw new DomainException(ErrorInfo.ERROR_0003, violation);
        }
        if (api.getApiName().length() > Code.API_NAME_MAX_LENGTH) {
            throw new DomainException(ErrorInfo.ERROR_0003, "api_name이 " + Code.API_NAME_MAX_LENGTH + "자를 넘음");
        }
        if (api.getRequestPath().length() > Code.REQUEST_PATH_MAX_LENGTH) {
            throw new DomainException(ErrorInfo.ERROR_0003, "request_path가 " + Code.REQUEST_PATH_MAX_LENGTH + "자를 넘음");
        }
    }

    private void _validRegister(Api api, List<Api> activeApis) {
        String violation = routeDomainService.findConflictViolation(api, activeApis);
        if (violation != null) {
            throw new DomainException(ErrorInfo.ERROR_0002, violation);
        }
    }

    private void _validModify(Api api, Api changed, List<Api> activeApis) {
        if (Code.YES.equals(api.getCancelYn())) {
            throw new DomainException(ErrorInfo.ERROR_0002, "이미 취소된 API");
        }
        // SQL로 직접 넣어 cancel_yn이 비었거나 다른 값인 행. 라우트로 적재되지 않음
        if (!Code.NO.equals(api.getCancelYn())) {
            throw new DomainException(ErrorInfo.ERROR_0002, "활성 상태가 아닌 API");
        }
        // 자신을 뺀 활성 행과 비교함
        List<Api> others = activeApis.stream().filter(other -> !other.getApiId().equals(changed.getApiId())).toList();
        String violation = routeDomainService.findConflictViolation(changed, others);
        if (violation != null) {
            throw new DomainException(ErrorInfo.ERROR_0002, violation);
        }
    }

    private void _validCancel(Api api, List<Api> activeApis) {
        if (Code.YES.equals(api.getCancelYn())) {
            throw new DomainException(ErrorInfo.ERROR_0002, "이미 취소된 API");
        }
        // SQL로 직접 넣어 cancel_yn이 비었거나 다른 값인 행. 라우트로 적재되지 않음
        if (!Code.NO.equals(api.getCancelYn())) {
            throw new DomainException(ErrorInfo.ERROR_0002, "활성 상태가 아닌 API");
        }
        // 활성 행이 없으면 적재가 거절되어, 취소한 라우트가 메모리의 목록에 남아 계속 열림
        if (activeApis.size() == 1) {
            throw new DomainException(ErrorInfo.ERROR_0002, "마지막 API는 취소할 수 없음");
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

    private ApiRegisterDomainServiceOutput _setRegisterOutput(Api api) {
        return MapperUtil.copyProperties(api, ApiRegisterDomainServiceOutput.class);
    }

    private ApiModifyDomainServiceOutput _setModifyOutput(Api api) {
        return MapperUtil.copyProperties(api, ApiModifyDomainServiceOutput.class);
    }

    private ApiCancelDomainServiceOutput _setCancelOutput(Api api) {
        return MapperUtil.copyProperties(api, ApiCancelDomainServiceOutput.class);
    }

    private ApiScrollQueryReaderInput _setScrollQueryInput(ApiScrollDomainServiceInput input) {
        return MapperUtil.copyProperties(input, ApiScrollQueryReaderInput.class);
    }

    private ApiScrollDomainServiceOutput _setScrollOutput(Slice<ApiScrollQueryReaderOutput> queryOutput) {
        /* =================================================================
         * DTO 선언 & Copy
         * ================================================================= */
        ApiScrollDomainServiceOutput output = new ApiScrollDomainServiceOutput();

        /* =================================================================
         * Inner DTO 선언 & Copy
         * ================================================================= */
        List<ApiScrollDomainServiceOutput.Row> grid = new ArrayList<>();
        for (ApiScrollQueryReaderOutput row : queryOutput.getContent()) {
            grid.add(MapperUtil.copyProperties(row, ApiScrollDomainServiceOutput.Row.class));
        }
        output.setGrid(grid);
        output.setTotalElements(grid.size());
        output.setHasNext(queryOutput.hasNext());

        /* =================================================================
         * DTO return
         * ================================================================= */
        return output;
    }
}
