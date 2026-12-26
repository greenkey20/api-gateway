package com.tradegene.api_gateway.commandservice.application.service;

import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.ports.in.UserUseCase;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.service.UserDomainService;
import com.tradegene.api_gateway.utils.MapperUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** 사용자 UseCase 구현. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService implements UserUseCase {

    private final UserDomainService userDomainService;

    @Override
    public Mono<UserLoginUseCaseOutput> login(UserLoginUseCaseInput input) {
        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        return userDomainService.login(_setLoginDomainServiceInput(input))
                /* =================================================================
                 * 출력값 조립
                 * ================================================================= */
                .map(this::_setLoginUseCaseOutput);
    }

    private UserLoginDomainServiceInput _setLoginDomainServiceInput(UserLoginUseCaseInput input) {
        return MapperUtil.copyProperties(input, UserLoginDomainServiceInput.class);
    }

    private UserLoginUseCaseOutput _setLoginUseCaseOutput(UserLoginDomainServiceOutput domainServiceOutput) {
        return MapperUtil.copyProperties(domainServiceOutput, UserLoginUseCaseOutput.class);
    }
}
