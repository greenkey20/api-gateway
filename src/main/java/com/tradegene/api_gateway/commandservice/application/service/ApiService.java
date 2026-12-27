package com.tradegene.api_gateway.commandservice.application.service;

import com.tradegene.api_gateway.commandservice.application.dto.*;
import com.tradegene.api_gateway.commandservice.application.ports.in.ApiUseCase;
import com.tradegene.api_gateway.commandservice.domain.dto.*;
import com.tradegene.api_gateway.commandservice.domain.service.ApiDomainService;
import com.tradegene.api_gateway.utils.MapperUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;

/** API 목록 UseCase 구현. 메서드 하나가 트랜잭션 하나이고, 돌려준 Mono가 끝날 때 커밋하거나 되돌림. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApiService implements ApiUseCase {

    private final ApiDomainService apiDomainService;

    @Override
    @Transactional
    public Mono<ApiRegisterUseCaseOutput> register(ApiRegisterUseCaseInput input) {

        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        ApiRegisterDomainServiceInput domainServiceInput = _setRegisterDomainServiceInput(input);
        return apiDomainService.register(domainServiceInput)
                /* =================================================================
                 * 출력값 조립
                 * ================================================================= */
                .map(this::_setRegisterUseCaseOutput);
    }

    @Override
    @Transactional
    public Mono<ApiModifyUseCaseOutput> modify(ApiModifyUseCaseInput input) {

        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        ApiModifyDomainServiceInput domainServiceInput = _setModifyDomainServiceInput(input);
        return apiDomainService.modify(domainServiceInput)
                /* =================================================================
                 * 출력값 조립
                 * ================================================================= */
                .map(this::_setModifyUseCaseOutput);
    }

    @Override
    @Transactional
    public Mono<ApiCancelUseCaseOutput> cancel(ApiCancelUseCaseInput input) {

        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        ApiCancelDomainServiceInput domainServiceInput = _setCancelDomainServiceInput(input);
        return apiDomainService.cancel(domainServiceInput)
                /* =================================================================
                 * 출력값 조립
                 * ================================================================= */
                .map(this::_setCancelUseCaseOutput);
    }

    @Override
    @Transactional(readOnly = true)
    public Mono<ApiScrollUseCaseOutput> scroll(ApiScrollUseCaseInput input) {

        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        ApiScrollDomainServiceInput domainServiceInput = _setScrollDomainServiceInput(input);
        return apiDomainService.scroll(domainServiceInput)
                /* =================================================================
                 * 출력값 조립
                 * ================================================================= */
                .map(this::_setScrollUseCaseOutput);
    }

    private ApiRegisterDomainServiceInput _setRegisterDomainServiceInput(ApiRegisterUseCaseInput input) {
        return MapperUtil.copyProperties(input, ApiRegisterDomainServiceInput.class);
    }

    private ApiRegisterUseCaseOutput _setRegisterUseCaseOutput(ApiRegisterDomainServiceOutput domainServiceOutput) {
        return MapperUtil.copyProperties(domainServiceOutput, ApiRegisterUseCaseOutput.class);
    }

    private ApiModifyDomainServiceInput _setModifyDomainServiceInput(ApiModifyUseCaseInput input) {
        return MapperUtil.copyProperties(input, ApiModifyDomainServiceInput.class);
    }

    private ApiModifyUseCaseOutput _setModifyUseCaseOutput(ApiModifyDomainServiceOutput domainServiceOutput) {
        return MapperUtil.copyProperties(domainServiceOutput, ApiModifyUseCaseOutput.class);
    }

    private ApiCancelDomainServiceInput _setCancelDomainServiceInput(ApiCancelUseCaseInput input) {
        return MapperUtil.copyProperties(input, ApiCancelDomainServiceInput.class);
    }

    private ApiCancelUseCaseOutput _setCancelUseCaseOutput(ApiCancelDomainServiceOutput domainServiceOutput) {
        return MapperUtil.copyProperties(domainServiceOutput, ApiCancelUseCaseOutput.class);
    }

    private ApiScrollDomainServiceInput _setScrollDomainServiceInput(ApiScrollUseCaseInput input) {
        return MapperUtil.copyProperties(input, ApiScrollDomainServiceInput.class);
    }

    private ApiScrollUseCaseOutput _setScrollUseCaseOutput(ApiScrollDomainServiceOutput domainServiceOutput) {
        /* =================================================================
         * DTO 선언 & Copy
         * ================================================================= */
        ApiScrollUseCaseOutput output = MapperUtil.copyProperties(domainServiceOutput, ApiScrollUseCaseOutput.class);

        /* =================================================================
         * Inner DTO 선언 & Copy
         * ================================================================= */
        List<ApiScrollUseCaseOutput.Row> grid = new ArrayList<>();
        for (ApiScrollDomainServiceOutput.Row temp : domainServiceOutput.getGrid()) {
            ApiScrollUseCaseOutput.Row row = new ApiScrollUseCaseOutput.Row();
            MapperUtil.copyProperties(temp, row);
            grid.add(row);
        }

        output.setGrid(grid);

        /* =================================================================
         * DTO return
         * ================================================================= */
        return output;
    }
}
