package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import io.netty.channel.Channel;
import io.netty.channel.ChannelOutboundBuffer;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.web.server.ServerWebExchange;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** 요청 1건의 접근 로그 상태. */
@Getter
@RequiredArgsConstructor
public class RequestLog {

    private final ServerWebExchange exchange;

    private final Channel channel; // 클라이언트와의 연결 (모의 요청이면 null)

    private final ChannelOutboundBuffer outboundBuffer; // 그 연결의 보내기 대기열. 닫히는 순간(본문 취소)까지만 남은 바이트를 볼 수 있고 그 뒤에는 0이 됨 → bodyUnsent에 적어 둠 (연결이 없거나 이미 닫혔으면 null)

    private final long startedAt; // 요청을 받은 때 (System.nanoTime)

    private final AtomicBoolean written = new AtomicBoolean(); // 이미 찍었는지

    private final AtomicBoolean bodyFailed = new AtomicBoolean(); // 요청 본문을 읽다가 오류가 났는지

    private final AtomicLong bodyBytes = new AtomicLong(); // 넘긴 응답 본문의 바이트 수

    private final AtomicBoolean bodyPassed = new AtomicBoolean(); // 응답 본문을 끝까지 넘겼는지

    private final AtomicBoolean bodyUnsent = new AtomicBoolean(); // 연결이 닫힐 때 넘긴 본문이 소켓에 다 쓰이지 못하고 남았는지
}
