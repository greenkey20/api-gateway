package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import io.netty.channel.Channel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.web.server.ServerWebExchange;

import java.util.concurrent.atomic.AtomicBoolean;

/** 요청 1건의 접근 로그 상태. */
@Getter
@RequiredArgsConstructor
public class RequestLog {

    private final ServerWebExchange exchange;

    private final Channel channel; // 클라이언트와의 연결 (모의 요청이면 null)

    private final long startedAt; // 요청을 받은 때 (System.nanoTime)

    private final AtomicBoolean written = new AtomicBoolean(); // 이미 찍었는지

    private final AtomicBoolean bodyFailed = new AtomicBoolean(); // 요청 본문을 읽다가 오류가 났는지
}
