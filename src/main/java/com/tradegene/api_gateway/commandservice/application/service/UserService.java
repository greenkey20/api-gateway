package com.tradegene.api_gateway.commandservice.application.service;

import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.ports.in.UserUseCase;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.service.UserDomainService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** 사용자 UseCase 구현. */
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
        UserLoginDomainServiceInput domainServiceInput = new UserLoginDomainServiceInput();
        domainServiceInput.setUserDefinedField(input.getUserDefinedField());
        domainServiceInput.setPassword(input.getPassword());
        domainServiceInput.setLoginIpAddress(input.getLoginIpAddress());
        return domainServiceInput;
    }

    private UserLoginUseCaseOutput _setLoginUseCaseOutput(UserLoginDomainServiceOutput domainServiceOutput) {
        UserLoginUseCaseOutput output = new UserLoginUseCaseOutput();
        output.setAccessToken(domainServiceOutput.getAccessToken());
        output.setExpiresIn(domainServiceOutput.getExpiresIn());
        output.setUserId(domainServiceOutput.getUserId());
        return output;
    }
}
