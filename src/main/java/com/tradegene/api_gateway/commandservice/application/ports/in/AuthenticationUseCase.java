package com.tradegene.api_gateway.commandservice.application.ports.in;

import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseOutput;
import reactor.core.publisher.Mono;

/**
 * 전달 요청의 JWT를 검증해 신원(사용자 ID·로그인 아이디)를 돌려줌.
 * 검증 실패는 DomainException(ERROR_1001) 오류 신호로 끝남 (빈 Mono를 돌려주지 않음).
 */
public interface AuthenticationUseCase {

    Mono<AuthenticationVerifyUseCaseOutput> verify(AuthenticationVerifyUseCaseInput input);
}
