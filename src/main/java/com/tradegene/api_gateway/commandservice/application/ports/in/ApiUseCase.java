package com.tradegene.api_gateway.commandservice.application.ports.in;

import com.tradegene.api_gateway.commandservice.application.dto.*;
import reactor.core.publisher.Mono;

/**
 * API 목록(라우트)의 등록, 수정, 취소. DB에만 저장함 → 라우트에 반영하려면 끝난 뒤 RouteUseCase.reload()를 부름.
 * - 결과를 받았을 때는 이미 커밋돼 있음. 실패하면 DomainException 오류 신호로 끝나고 저장한 것은 되돌려짐
 *   (0001 필수 칸 누락, 0002 없거나 취소된 대상, 함께 둘 수 없는 행, 0003 형식 오류)
 * - Reactor Context에 로그인 아이디(RequestAttributes.EMPLOYEE_NUMBER)가 있어야 함. 없으면 0001
 */
public interface ApiUseCase {

    Mono<ApiRegisterUseCaseOutput> register(ApiRegisterUseCaseInput input);

    Mono<ApiModifyUseCaseOutput> modify(ApiModifyUseCaseInput input);

    Mono<ApiCancelUseCaseOutput> cancel(ApiCancelUseCaseInput input);
}
