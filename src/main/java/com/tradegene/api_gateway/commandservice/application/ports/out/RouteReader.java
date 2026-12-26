package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;

import java.util.List;

/** 설정 파일의 라우트. DB 목록과 비교할 때만 읽음. */
public interface RouteReader {

    /** routeId, predicates, filters, uri만 채움 */
    List<RouteLoadDomainServiceOutput.Row> findAll();
}
