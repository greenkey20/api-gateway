package com.tradegene.api_gateway.commandservice.infrastructure.adapter.web;

import com.tradegene.api_gateway.commandservice.application.dto.*;
import com.tradegene.api_gateway.commandservice.application.ports.in.ApiUseCase;
import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.*;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.utils.MapperUtil;
import com.tradegene.api_gateway.web.ApiResponse;
import com.tradegene.api_gateway.web.QueryString;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * API 목록(라우트) 관리 API. 저장이 끝나면 다른 인스턴스에 신호를 보내고 이 인스턴스의 라우트에 바로 반영함 (ADR-036, ADR-040).
 * gateway.admin.enabled=true일 때만 만들어짐 (꺼져 있으면 404). 인증은 AdminAuthenticationFilter가 먼저 함.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/api")
@ConditionalOnProperty(name = "gateway.admin.enabled", havingValue = "true")
public class ApiController {

    private final ApiUseCase apiUseCase;
    private final RouteUseCase routeUseCase;

    @Value("${gateway.admin.timeout}")
    private Duration timeout;

    @PostMapping("/register")
    public Mono<ResponseEntity<ApiResponse<ApiRegisterResponse>>> register(@RequestBody ApiRegisterRequest request) {

        /* =================================================================
         * UseCase 호출
         * ================================================================= */
        ApiRegisterUseCaseInput useCaseInput = _setRegisterUseCaseInput(request);
        return _saveAndReload(apiUseCase.register(useCaseInput))
                .map(useCaseOutput -> {

                    /* =================================================================
                     * 출력값 조립
                     * ================================================================= */
                    ApiRegisterResponse response = _setRegisterResponse(useCaseOutput);

                    return new ResponseEntity<>(ApiResponse.success(response), HttpStatus.OK);
                });
    }

    @PostMapping("/modify")
    public Mono<ResponseEntity<ApiResponse<ApiModifyResponse>>> modify(@RequestBody ApiModifyRequest request) {

        /* =================================================================
         * UseCase 호출
         * ================================================================= */
        ApiModifyUseCaseInput useCaseInput = _setModifyUseCaseInput(request);
        return _saveAndReload(apiUseCase.modify(useCaseInput))
                .map(useCaseOutput -> {

                    /* =================================================================
                     * 출력값 조립
                     * ================================================================= */
                    ApiModifyResponse response = _setModifyResponse(useCaseOutput);

                    return new ResponseEntity<>(ApiResponse.success(response), HttpStatus.OK);
                });
    }

    @PostMapping("/cancel")
    public Mono<ResponseEntity<ApiResponse<ApiCancelResponse>>> cancel(@RequestBody ApiCancelRequest request) {

        /* =================================================================
         * UseCase 호출
         * ================================================================= */
        ApiCancelUseCaseInput useCaseInput = _setCancelUseCaseInput(request);
        return _saveAndReload(apiUseCase.cancel(useCaseInput))
                .map(useCaseOutput -> {

                    /* =================================================================
                     * 출력값 조립
                     * ================================================================= */
                    ApiCancelResponse response = _setCancelResponse(useCaseOutput);

                    return new ResponseEntity<>(ApiResponse.success(response), HttpStatus.OK);
                });
    }

    @GetMapping("/scroll")
    public Mono<ResponseEntity<ApiResponse<ApiScrollResponse>>> scroll(@QueryString ApiScrollRequest request) {

        /* =================================================================
         * UseCase 호출
         * ================================================================= */
        ApiScrollUseCaseInput useCaseInput = _setScrollUseCaseInput(request);
        // SQL을 보낸 뒤 DB가 멎으면 SQL 제한 시간으로는 끊기지 않아 여기서도 제한 시간을 둠 (_saveAndReload와 같음)
        return apiUseCase.scroll(useCaseInput).timeout(timeout)
                .map(useCaseOutput -> {

                    /* =================================================================
                     * 출력값 조립
                     * ================================================================= */
                    ApiScrollResponse response = _setScrollResponse(useCaseOutput);

                    return new ResponseEntity<>(ApiResponse.success(response), HttpStatus.OK);
                });
    }

    /**
     * 저장이 커밋된 뒤에 모든 인스턴스의 라우트를 다시 적재함.
     * - 제한 시간은 트랜잭션 바깥인 여기서 저장에만 걺: SQL을 보낸 뒤 DB가 멎으면 SQL 제한 시간(DB가 재는 값)으로는 끊기지 않음.
     *   시간을 넘기면 저장됐는지 알 수 없음 (9999)
     * - 자기 목록을 적재하지 못해도 저장한 것은 되돌리지 않음 (1008). 원인은 RouteUseCase가 로그로 남김
     */
    private <T> Mono<T> _saveAndReload(Mono<T> save) {
        return save.timeout(timeout)
                .flatMap(output -> routeUseCase.reloadAll()
                        .onErrorMap(ex -> new DomainException(ErrorInfo.ERROR_1008, "저장했으나 라우트에 반영하지 못함"))
                        .thenReturn(output));
    }

    private ApiRegisterUseCaseInput _setRegisterUseCaseInput(ApiRegisterRequest request) {
        return MapperUtil.copyProperties(request, ApiRegisterUseCaseInput.class);
    }

    private ApiRegisterResponse _setRegisterResponse(ApiRegisterUseCaseOutput useCaseOutput) {
        return MapperUtil.copyProperties(useCaseOutput, ApiRegisterResponse.class);
    }

    private ApiModifyUseCaseInput _setModifyUseCaseInput(ApiModifyRequest request) {
        return MapperUtil.copyProperties(request, ApiModifyUseCaseInput.class);
    }

    private ApiModifyResponse _setModifyResponse(ApiModifyUseCaseOutput useCaseOutput) {
        return MapperUtil.copyProperties(useCaseOutput, ApiModifyResponse.class);
    }

    private ApiCancelUseCaseInput _setCancelUseCaseInput(ApiCancelRequest request) {
        return MapperUtil.copyProperties(request, ApiCancelUseCaseInput.class);
    }

    private ApiCancelResponse _setCancelResponse(ApiCancelUseCaseOutput useCaseOutput) {
        return MapperUtil.copyProperties(useCaseOutput, ApiCancelResponse.class);
    }

    private ApiScrollUseCaseInput _setScrollUseCaseInput(ApiScrollRequest request) {
        return MapperUtil.copyProperties(request, ApiScrollUseCaseInput.class);
    }

    private ApiScrollResponse _setScrollResponse(ApiScrollUseCaseOutput useCaseOutput) {
        /* =================================================================
         * DTO 선언 & Copy
         * ================================================================= */
        ApiScrollResponse response = MapperUtil.copyProperties(useCaseOutput, ApiScrollResponse.class);

        /* =================================================================
         * Inner DTO 선언 & Copy
         * ================================================================= */
        List<ApiScrollResponse.Row> grid = new ArrayList<>();
        for (ApiScrollUseCaseOutput.Row temp : useCaseOutput.getGrid()) {
            ApiScrollResponse.Row row = new ApiScrollResponse.Row();
            MapperUtil.copyProperties(temp, row);
            grid.add(row);
        }

        response.setGrid(grid);

        /* =================================================================
         * DTO return
         * ================================================================= */
        return response;
    }
}
