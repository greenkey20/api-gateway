package com.tradegene.api_gateway.commandservice.application.service;

import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.ports.in.AuthenticationUseCase;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.service.AuthenticationDomainService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * JWT 검증 UseCase 구현. 서명 검증은 I/O 없는 CPU 계산이라 요청을 받은 스레드에서 바로 함 (스레드 전환 없음).
 * DomainService가 던진 예외는 Mono.fromCallable 안에서 오류 신호가 됨.
 */
@Service
@RequiredArgsConstructor
public class AuthenticationService implements AuthenticationUseCase {

    private final AuthenticationDomainService authenticationDomainService;

    @Override
    public Mono<AuthenticationVerifyUseCaseOutput> verify(AuthenticationVerifyUseCaseInput input) {
        /* =================================================================
         * DomainService 호출
         * ================================================================= */
        return Mono.fromCallable(() -> authenticationDomainService.verify(_setVerifyDomainServiceInput(input)))
                /* =================================================================
                 * 출력값 조립
                 * ================================================================= */
                .map(this::_setVerifyUseCaseOutput);
    }

    private AuthenticationVerifyDomainServiceInput _setVerifyDomainServiceInput(AuthenticationVerifyUseCaseInput input) {
        AuthenticationVerifyDomainServiceInput domainServiceInput = new AuthenticationVerifyDomainServiceInput();
        domainServiceInput.setToken(input.getToken());
        domainServiceInput.setSource(input.getSource());
        return domainServiceInput;
    }

    private AuthenticationVerifyUseCaseOutput _setVerifyUseCaseOutput(AuthenticationVerifyDomainServiceOutput domainServiceOutput) {
        AuthenticationVerifyUseCaseOutput output = new AuthenticationVerifyUseCaseOutput();
        output.setUserId(domainServiceOutput.getUserId());
        output.setEmployeeNumber(domainServiceOutput.getEmployeeNumber());
        return output;
    }
}
