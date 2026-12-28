package com.tradegene.api_gateway.commandservice.application.ports.in;

import reactor.core.publisher.Mono;

/** 라우트 목록 적재. */
public interface RouteUseCase {

    /**
     * DB의 API 목록을 다시 읽어 라우트에 반영함. 끝나면 부르기 전에 저장한 값까지 반영된 상태임.
     * - 겹쳐 불러도 하나씩 차례로 하고, 아직 시작하지 않은 적재가 있으면 그 결과를 함께 받음. 부른 쪽이 취소해도 시작한 적재는 끝까지 함
     * - 실패하면 오류 신호로 끝나고 라우트는 이전 목록 그대로임 (교체 도중에 제한 시간이 끝난 드문 경우에는 새 목록일 수 있음, ADR-040). 실패 로그는 여기서 남김
     * - gateway.route.source가 properties면 아무것도 하지 않고, compare면 설정 파일의 라우트와 비교만 함 (다르면 오류 신호)
     */
    Mono<Void> reload();

    /**
     * 모든 인스턴스의 라우트를 다시 적재함: 다른 인스턴스에 신호를 보낸 뒤 자기 목록을 적재함. 저장이 커밋된 뒤에 부름.
     * - 신호를 보내지 못해도 오류로 끝나지 않음 → 다른 인스턴스는 주기적 재적재로 맞춰짐
     * - 신호는 gateway.route.source가 database일 때만 보냄. 그 밖에는 reload()와 같음
     */
    Mono<Void> reloadAll();
}
