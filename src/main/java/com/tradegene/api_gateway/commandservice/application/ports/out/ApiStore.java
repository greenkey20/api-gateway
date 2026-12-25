package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.domain.model.Api;
import reactor.core.publisher.Mono;

/** API 목록 저장. */
public interface ApiStore {

    /**
     * apiId가 없으면 등록, 있으면 수정 (취소는 cancelYn을 Y로 바꾼 수정).
     * - 등록: cancelYn은 N, 감사 칸 4개를 채움 (넘긴 값은 쓰지 않음)
     * - 수정: lastModifiedBy·lastModifiedAt만 새로 채움. createdBy·createdAt은 DB 값이 그대로 남음.
     *   나머지 칸은 넘긴 값으로 모두 덮어씀 → 조회한 객체를 고쳐서 넘겨야 함
     *   없는 번호를 넘기면 오류 없이 아무 행도 바뀌지 않음 → 있는 번호인지 먼저 조회해야 함
     * 넘긴 객체는 바꾸지 않음. 번호와 감사 칸은 돌려준 객체에서 읽음 (수정 때 createdBy·createdAt은 넘긴 값 그대로임).
     * 사번이 비었으면(0001)·수정하는 행의 cancelYn이 Y·N이 아니면(0003) 저장하지 않고 DomainException 오류 신호.
     *
     * @param employeeNumber 저장하는 사용자의 사번 (검증된 값)
     */
    Mono<Api> save(Api api, String employeeNumber);
}
