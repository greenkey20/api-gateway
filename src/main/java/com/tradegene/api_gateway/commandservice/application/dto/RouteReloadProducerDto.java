package com.tradegene.api_gateway.commandservice.application.dto;

import lombok.Data;

/** 라우트를 다시 적재하라는 신호. 받는 쪽이 DB를 모두 다시 읽으므로 칸이 없음. */
@Data
public class RouteReloadProducerDto {
}
