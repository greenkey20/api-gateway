package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.FailureReasonException;
import com.tradegene.api_gateway.web.RequestAttributes;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.netty.channel.Channel;
import io.netty.channel.ChannelOutboundBuffer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.slf4j.MDC;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.Connection;
import reactor.netty.channel.AbortedException;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 접근 로그 필터: 요청 1건이 끝나면 1줄을 남김 (ADR-006·ADR-022). 전용 logger(access-log)는 LOG_LEVEL과 관계없이 INFO임.
 * - 찍는 시점: 정상 = 응답을 다 보낸 뒤, 응답 전 오류 = 전역 예외 처리기가 상태를 정해 응답을 확정할 때,
 *   응답 중 오류(aborted)·클라이언트 끊김(cancel) = 바로, 웹소켓 = 연결이 닫힐 때(status=101, 누가 닫았는지는 구분하지 않고 complete). 겹쳐도 요청마다 1줄
 * - uri = 처음 받은 경로만. 쿼리 문자열·헤더·쿠키·본문은 토큰이나 고객 정보가 들어올 수 있어 남기지 않음. 없는 값은 -
 * - 헬스 체크·지표 수집(/metrics)의 성공(2xx)은 남기지 않음
 * 같은 시점에 요청 전체 시간을 지표(api-gateway.requests)로도 남김. 하위 서비스의 응답 헤더까지의 시간은 라이브러리 지표(spring.cloud.gateway.requests)로 봄.
 * 라이브러리 지표에는 인증 거절과 시간 초과가 없어 라우트별 오류 수는 이 지표로 셈
 */
@Slf4j(topic = "access-log")
@Component
@RequiredArgsConstructor
public class AccessLogFilter implements WebFilter, Ordered {

    // TraceIdFilter 바로 뒤, CORS 앞 → CORS 거절도 남음
    private static final int ORDER = TraceIdFilter.ORDER + 1;

    private static final String END_COMPLETE = "complete";

    private static final String END_ABORTED = "aborted";

    private static final String END_CANCEL = "cancel";

    private static final String NONE = "-";

    private static final String METRICS_PATH = "/metrics";

    private static final String REQUESTS_METRIC = "api-gateway.requests";

    private final MeterRegistry meterRegistry;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return Mono.defer(() -> {
            Channel channel = _clientChannel(exchange.getResponse());
            RequestLog requestLog = new RequestLog(exchange, channel, channel == null ? null : channel.unsafe().outboundBuffer(),
                    System.nanoTime());
            // doFinally는 오류가 바깥(전역 예외 처리기)으로 나간 뒤에 불려 응답 확정 전후를 구분하지 못함 → 신호마다 나눠 받음
            return chain.filter(_withBodyMarks(requestLog))
                    .doOnSuccess(ignored -> _onComplete(requestLog))
                    .doOnError(ex -> _onError(requestLog, ex))
                    .doOnCancel(() -> _onCancel(requestLog));
        });
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    /**
     * 본문 내용은 보지 않고 두 가지만 표시함
     * - 요청 본문을 읽다가 난 오류인지: 강제 종료(RST)는 채널이 닫힌 것으로 바뀌기 전에 본문 오류가 먼저 와 연결 상태로는 알 수 없음
     * - 응답 본문을 끝까지 보냈는지: 다 받은 클라이언트가 필터가 끝나기 전에 연결을 닫을 수 있어 연결 상태로는 도중에 끊긴 것과 구분되지 않음
     */
    private ServerWebExchange _withBodyMarks(RequestLog requestLog) {
        ServerHttpRequest request = new ServerHttpRequestDecorator(requestLog.getExchange().getRequest()) {
            @Override
            public Flux<DataBuffer> getBody() {
                return super.getBody().doOnError(ex -> requestLog.getBodyFailed().set(true));
            }
        };
        ServerHttpResponse response = new ServerHttpResponseDecorator(requestLog.getExchange().getResponse()) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                // Mono는 그대로 Mono로 넘김 → Spring이 본문을 만든 뒤에 응답을 확정하는 처리를 유지함
                return super.writeWith(body instanceof Mono
                        ? Mono.from(body).doOnSuccess(ignored -> requestLog.getBodyPassed().set(true))
                        : _withSentMark(requestLog, Flux.from(body).doOnNext(buffer -> _onBodyBuffer(requestLog, buffer))));
            }

            @Override
            public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
                return super.writeAndFlushWith(_withSentMark(requestLog, Flux.from(body)));
            }
        };
        return requestLog.getExchange().mutate().request(request).response(response).build();
    }

    /** 연결이 닫히면 reactor-netty가 본문에 취소를 보냄 (본문이 이미 끝났어도) → 소켓에 쓰지 못한 것이 남았는지 그때 봄 */
    private <T> Flux<T> _withSentMark(RequestLog requestLog, Flux<T> body) {
        return body.doOnComplete(() -> requestLog.getBodyPassed().set(true))
                .doOnCancel(() -> requestLog.getBodyUnsent().set(_hasPendingWrite(requestLog)));
    }

    /** 클라이언트는 Content-Length만큼 받으면 바로 닫을 수 있음 → 하위 응답의 완료 신호를 기다리지 않고 바이트 수로도 끝을 앎 */
    private void _onBodyBuffer(RequestLog requestLog, DataBuffer buffer) {
        long contentLength = requestLog.getExchange().getResponse().getHeaders().getContentLength();
        if (requestLog.getBodyBytes().addAndGet(buffer.readableByteCount()) == contentLength) {
            requestLog.getBodyPassed().set(true);
        }
    }

    /** 응답을 다 받은 클라이언트가 바로 닫으면 필터가 끝나기 전에 취소가 먼저 올 수 있음 */
    private void _onCancel(RequestLog requestLog) {
        boolean sent = requestLog.getExchange().getResponse().isCommitted() && _isResponseSent(requestLog);
        _write(requestLog, sent ? END_COMPLETE : END_CANCEL);
    }

    private void _onComplete(RequestLog requestLog) {
        if (_isWebSocketOpened(requestLog)) {
            // 필터는 연결을 맺자마자 끝남 → 클라이언트와의 연결이 닫힐 때 남김 (이미 닫혔으면 바로 불림)
            requestLog.getChannel().closeFuture().addListener(
                    ignored -> _write(requestLog, END_COMPLETE, HttpStatus.SWITCHING_PROTOCOLS));
            return;
        }
        if (requestLog.getExchange().getResponse().isCommitted()) {
            // 응답을 보내던 중 클라이언트가 끊으면 reactor-netty가 취소가 아니라 완료 신호를 줌 → 보낸 정도와 연결 상태로 구분함
            _write(requestLog, _isClientGone(requestLog) && !_isResponseSent(requestLog) ? END_CANCEL : END_COMPLETE);
            return;
        }
        // 본문 없이 끝난 응답(CORS 거절 등)은 필터가 모두 끝난 뒤에 확정됨
        _writeAtCommit(requestLog);
    }

    private void _onError(RequestLog requestLog, Throwable ex) {
        ServerHttpResponse response = requestLog.getExchange().getResponse();
        if (!response.isCommitted()) {
            // 요청 본문을 받던 중 클라이언트가 끊으면 취소가 아니라 오류로 올 수 있음. 전역 예외 처리기가 만드는 500은 받을 상대가 없으므로 남기지 않음.
            // 예외 종류만으로는 하위 서비스 쪽 끊김과 구분되지 않아 클라이언트 연결과 요청 본문만 봄
            if (_isClientDisconnected(requestLog) || (requestLog.getBodyFailed().get() && ex instanceof IOException)) {
                // 연결 오류일 때만 표시함 → 끊긴 뒤에 난 게이트웨이 결함은 처리기가 ERROR로 남김
                if (ex instanceof IOException || ex instanceof AbortedException) {
                    requestLog.getExchange().getAttributes().put(RequestAttributes.CLIENT_DISCONNECTED, true);
                }
                _write(requestLog, END_CANCEL);
                return;
            }
            _writeAtCommit(requestLog);
            // 확인과 등록 사이에 다른 스레드가 응답을 확정했으면 등록한 작업이 불리지 않을 수 있음
            if (!response.isCommitted()) {
                return;
            }
        }
        _writeAborted(requestLog, ex);
    }

    private void _writeAtCommit(RequestLog requestLog) {
        requestLog.getExchange().getResponse().beforeCommit(
                () -> Mono.fromRunnable(() -> _write(requestLog, END_COMPLETE)));
    }

    /** 응답을 보내던 중의 오류는 전역 예외 처리기가 응답으로 바꾸지 못함 → 오류 코드를 여기서 적음 */
    private void _writeAborted(RequestLog requestLog, Throwable ex) {
        if (ex instanceof DomainException) {
            Map<String, Object> attributes = requestLog.getExchange().getAttributes();
            attributes.put(RequestAttributes.ERROR_CODE, ((DomainException) ex).getErrorInfo().getCode());
            String reason = FailureReasonException.reasonOf(ex);
            if (reason != null) {
                attributes.put(RequestAttributes.FAILURE_REASON, reason);
            }
        }
        // 클라이언트가 먼저 끊은 것이 응답 쓰기 오류(AbortedException)로 올 수도 있음. 쓰지 못한 것이므로 넘긴 정도는 보지 않음
        if (ex instanceof AbortedException || _isClientGone(requestLog)) {
            _write(requestLog, END_CANCEL);
            return;
        }
        _write(requestLog, END_ABORTED);
    }

    /** 응답이 끝나면 reactor-netty가 응답 객체의 채널을 늘 닫힌 것으로 보이는 가짜로 바꿈 → 요청을 받을 때 실제 채널을 잡아 둠 */
    private Channel _clientChannel(ServerHttpResponse response) {
        try {
            Object nativeResponse = ServerHttpResponseDecorator.getNativeResponse(response);
            return nativeResponse instanceof Connection ? ((Connection) nativeResponse).channel() : null;
        } catch (IllegalStateException e) {
            // 실제 연결이 없는 모의 응답은 네이티브 응답을 주지 않음
            return null;
        }
    }

    /** 하위 응답을 전달하던 중 클라이언트와의 연결이 닫혔는지. 게이트웨이가 직접 만든 응답(로그인·지표)은 짧아 보지 않음 */
    private boolean _isClientGone(RequestLog requestLog) {
        return requestLog.getExchange().getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR) != null
                && _isClientDisconnected(requestLog);
    }

    /** 확정된 응답을 소켓에 다 썼는지. 본문이 없는 응답은 헤더를 보내면 끝이라 본문을 넘기기 전에 연결이 닫힐 수 있음 */
    private boolean _isResponseSent(RequestLog requestLog) {
        if (requestLog.getBodyUnsent().get() || _hasPendingWrite(requestLog)) {
            return false;
        }
        ServerHttpResponse response = requestLog.getExchange().getResponse();
        HttpStatusCode status = response.getStatusCode();
        return requestLog.getBodyPassed().get()
                || requestLog.getExchange().getRequest().getMethod() == HttpMethod.HEAD
                || status == HttpStatus.NO_CONTENT || status == HttpStatus.RESET_CONTENT || status == HttpStatus.NOT_MODIFIED
                || response.getHeaders().getContentLength() == 0;
    }

    /** 연결의 보내기 대기열에 아직 소켓에 쓰지 못한 것이 있는지. 알 수 없으면 있는 것으로 봄 */
    private boolean _hasPendingWrite(RequestLog requestLog) {
        ChannelOutboundBuffer outboundBuffer = requestLog.getOutboundBuffer();
        return outboundBuffer == null || outboundBuffer.totalPendingWriteBytes() > 0;
    }

    private boolean _isClientDisconnected(RequestLog requestLog) {
        return requestLog.getChannel() != null && !requestLog.getChannel().isActive();
    }

    /**
     * 웹소켓으로 바뀐 연결인지 (오류 없이 끝난 요청에서만 봄). 조건은 WebsocketRoutingFilter가 웹소켓으로 넘기는 조건과 같음.
     * 응답 객체의 상태는 웹소켓이어도 200이라 구분에 쓰지 못함
     */
    private boolean _isWebSocketOpened(RequestLog requestLog) {
        ServerWebExchange exchange = requestLog.getExchange();
        return requestLog.getChannel() != null && exchange.getResponse().isCommitted()
                && exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR) != null
                && "websocket".equalsIgnoreCase(exchange.getRequest().getHeaders().getUpgrade());
    }

    private void _write(RequestLog requestLog, String end) {
        _write(requestLog, end, _status(requestLog.getExchange().getResponse(), end));
    }

    private void _write(RequestLog requestLog, String end, HttpStatusCode status) {
        if (!requestLog.getWritten().compareAndSet(false, true)) {
            return;
        }
        ServerWebExchange exchange = requestLog.getExchange();
        String path = exchange.getRequest().getPath().value();
        if (_isMetricsSuccess(path, status, end)) {
            return;
        }

        long elapsedNanos = System.nanoTime() - requestLog.getStartedAt();
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        String routeId = route == null ? NONE : route.getId();
        String statusCode = status == null ? NONE : String.valueOf(status.value());
        String errorCode = exchange.getAttributeOrDefault(RequestAttributes.ERROR_CODE, NONE);
        try (MDC.MDCCloseable ignored = MDC.putCloseable(RequestAttributes.TRACE_ID_MDC_KEY,
                exchange.getAttribute(RequestAttributes.TRACE_ID))) {
            log.info("access method={} uri={} route={} status={} elapsedMs={} userId={} errorCode={} reason={} end={}",
                    exchange.getRequest().getMethod(), path, routeId, statusCode, TimeUnit.NANOSECONDS.toMillis(elapsedNanos),
                    exchange.getAttributeOrDefault(RequestAttributes.USER_ID, NONE), errorCode,
                    exchange.getAttributeOrDefault(RequestAttributes.FAILURE_REASON, NONE), end);
        }
        // 웹소켓은 연결이 열려 있던 시간이라 지연으로 세지 않음
        if (status != HttpStatus.SWITCHING_PROTOCOLS) {
            _record(routeId, statusCode, errorCode, end, elapsedNanos);
        }
    }

    /** 태그는 값의 종류가 정해진 것만 씀. 경로·사용자 ID·trace_id를 넣으면 지표가 끝없이 늘고 개인 정보가 남음 */
    private void _record(String routeId, String statusCode, String errorCode, String end, long elapsedNanos) {
        Timer.builder(REQUESTS_METRIC)
                .description("요청을 받은 때부터 응답을 다 보낼 때까지의 시간")
                .tag("route", routeId)
                .tag("status", statusCode)
                .tag("errorCode", errorCode)
                .tag("end", end)
                .register(meterRegistry)
                .record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    /** 응답을 확정하기 전에 클라이언트가 끊었으면 보낸 상태가 없음 → null */
    private HttpStatusCode _status(ServerHttpResponse response, String end) {
        return END_CANCEL.equals(end) && !response.isCommitted() ? null : response.getStatusCode();
    }

    private boolean _isMetricsSuccess(String path, HttpStatusCode status, String end) {
        return END_COMPLETE.equals(end) && status != null && status.is2xxSuccessful()
                && (path.equals(METRICS_PATH) || path.startsWith(METRICS_PATH + "/"));
    }
}
