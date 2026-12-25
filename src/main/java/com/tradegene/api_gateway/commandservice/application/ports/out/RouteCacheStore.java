package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.domain.dto.RouteBuildDomainServiceOutput;

import java.util.List;

/**
 * 게이트웨이가 쓰는 라우트 목록. 게이트웨이 메모리의 목록이고 Redis가 아님 (기존 서비스의 CacheStore는 Redis).
 * replace와 compare는 라우트를 만드는 동안 스레드를 막을 수 있으므로 이벤트 루프에서 부르지 않음.
 */
public interface RouteCacheStore {

    /** 목록 전체를 한 번에 바꿈. 실패하면 예외를 던지고 이전 목록을 그대로 둠. */
    void replace(List<RouteBuildDomainServiceOutput.Row> routes);

    /** 설정 파일의 라우트와 비교함. 다르면 다른 점을 적은 DomainException(1008). */
    void compare(List<RouteBuildDomainServiceOutput.Row> routes);

    /** 라우트를 쓸 수 있는지. DB 목록을 쓰는데 아직 한 번도 적재하지 못했으면 false. */
    boolean isLoaded();
}
