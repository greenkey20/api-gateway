package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.domain.model.Api;
import reactor.core.publisher.Mono;

/** API 목록 저장. */
public interface ApiStore {

    /**
     * apiId가 없으면 등록, 있으면 수정 (취소는 cancelYn을 Y로 바꾼 수정).
     * - 수정은 등록자와 등록 시각을 뺀 모든 칸을 넘긴 값으로 덮어씀 → 조회한 객체를 고쳐서 넘겨야 함
     * - 값이 바뀌지 않아도 수정자와 수정 시각이 바뀜
     * - 없는 번호를 넘기면 오류 없이 아무 행도 바뀌지 않음 → 있는 번호인지 먼저 조회해야 함
     * - cancelYn은 채우거나 검사하지 않음 → 부르는 쪽(도메인 서비스)이 정해서 넘김
     * 등록/수정 기록 칸은 Reactor Context의 로그인 아이디(RequestAttributes.EMPLOYEE_NUMBER)와 저장 시각으로 채워짐.
     * 로그인 아이디가 없으면 저장하지 않고 DomainException(0001) 오류 신호.
     * 번호와 기록 칸은 넘긴 객체에 바로 채워짐.
     */
    Mono<Api> save(Api api);
}
