package com.tradegene.api_gateway.commandservice.application.ports.in;

import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseOutput;
import reactor.core.publisher.Mono;

/**
 * SDK 로그인: common에서 로그인 아이디·비밀번호를 확인받고 게이트웨이 토큰을 발행함 (ADR-033).
 * 실패는 DomainException 오류 신호로 끝남 (0001 필수값 누락, 1001 로그인 거절, 1005 common 이용 불가, 1006 시간 초과).
 */
public interface UserUseCase {

    Mono<UserLoginUseCaseOutput> login(UserLoginUseCaseInput input);
}
