package com.tradegene.api_gateway.commandservice.application.ports.in;

import reactor.core.publisher.Mono;

/** 라우트 목록 적재. */
public interface RouteUseCase {

    /**
     * DB의 API 목록을 다시 읽어 라우트에 반영함. 끝나면 부르기 전에 저장한 값까지 반영된 상태임.
     * - 겹쳐 불러도 하나씩 차례로 하고, 부른 쪽이 취소해도 시작한 적재는 끝까지 함
     * - 실패하면 오류 신호로 끝나고 라우트는 이전 목록 그대로임. 실패 로그는 여기서 남김
     * - gateway.route.source가 properties면 아무것도 하지 않고, compare면 설정 파일의 라우트와 비교만 함 (다르면 오류 신호)
     */
    Mono<Void> reload();
}
