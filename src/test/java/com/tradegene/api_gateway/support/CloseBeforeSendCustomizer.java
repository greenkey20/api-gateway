package com.tradegene.api_gateway.support;

import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import reactor.netty.http.client.HttpClient;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 요청 헤더를 보내기 직전(doOnRequest)에 연결을 끊어 "보내기 전 끊김"을 만드는 테스트용 설정.
 * 클라이언트가 요청을 시도한 횟수도 함께 셈 (자동 재전송이 일어나면 요청 1건에 시도 2번).
 */
public final class CloseBeforeSendCustomizer implements HttpClientCustomizer {

    /** 보내기 전 끊김을 만드는 방식. */
    public enum Cut {

        // 채널을 닫기만 함
        CLOSE,
        // RST를 받았을 때 리눅스가 주는 오류 신호("Connection reset by peer")를 채널에 넣고 닫음.
        // 윈도우는 같은 상황의 문구가 "Connection reset"이라 실제 RST로는 이 신호를 만들 수 없음
        RESET_BY_PEER
    }

    private final AtomicInteger attemptCount = new AtomicInteger();

    private final AtomicReference<Cut> cutNext = new AtomicReference<>();

    @Override
    public HttpClient customize(HttpClient httpClient) {
        return httpClient.doOnRequest((request, connection) -> {
            attemptCount.incrementAndGet();
            Cut cut = cutNext.getAndSet(null);
            if (cut == null) {
                return;
            }
            if (cut == Cut.RESET_BY_PEER) {
                connection.channel().pipeline().fireExceptionCaught(new IOException("Connection reset by peer"));
            }
            connection.channel().close();
        });
    }

    /** 다음 시도 1번만 보내기 직전에 끊음. */
    public void cutNextAttempt(Cut cut) {
        cutNext.set(cut);
    }

    public int attemptCount() {
        return attemptCount.get();
    }

    public void clear() {
        attemptCount.set(0);
        cutNext.set(null);
    }
}
