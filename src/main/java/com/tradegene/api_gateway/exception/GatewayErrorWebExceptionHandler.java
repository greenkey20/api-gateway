package com.tradegene.api_gateway.exception;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.web.ApiResponse;
import com.tradegene.api_gateway.web.RequestAttributes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.TypeMismatchException;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.MissingRequestValueException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.List;

/**
 * 게이트웨이 전역 예외 처리: 게이트웨이가 직접 만드는 오류를 기존 MSA 공통 응답 형식(ApiResponse)의 오류 응답으로 바꿈
 * (starter RestErrorHandler와 같은 규칙: 프레임워크 예외를 DomainException으로 바꿔 한 곳에서 응답을 만듦).
 * Spring Boot 기본 처리기(DefaultErrorWebExceptionHandler)는 ErrorWebExceptionHandler 빈이 없을 때만 만들어지므로
 * (ErrorWebFluxAutoConfiguration의 @ConditionalOnMissingBean) 이 클래스가 그 처리기를 대신함.
 * - DomainException → errorInfo의 코드·문구·상태, extraMessage = 예외 문구("문구" 또는 "문구 - 추가 문구").
 *   로그: 4xx(업무 거절) = WARN 1줄 (스택 없음), 5xx = ERROR + 스택. 서버(LOG_LEVEL=ERROR)에서 4xx 거절은 접근 로그로 봄 (ADR-022)
 * - 입력 오류 ServerWebInputException(본문을 읽지 못함, 칸의 형이 다름, 필수 질의 파라미터 없음) → DomainException(0003, 파라미터가 없으면 0001)과 같음.
 *   문구는 starter RestErrorHandler와 같고, 입력한 값은 넣지 않음
 * - 404 ResponseStatusException(매칭되는 경로 없음) → DomainException(1003)과 같음
 * - 그 밖 4xx ResponseStatusException(405·406·415 등) → DomainException(1009)과 같고 상태는 원래 4xx, WARN 1줄 (스택 없음).
 *   프레임워크 사유 문구는 응답에 넣지 않음
 * - 하위 서비스 연결 실패(ConnectException, 연결 시간 초과 포함. NoRouteToHostException)·이름 풀이 실패(UnknownHostException) → 1005, 504 ResponseStatusException → 1006.
 *   extraMessage는 고정 문구만 (예외 문구에 내부 주소가 있음). 예외 자체의 종류만 보고 원인 사슬은 뒤지지 않음
 *   → 요청을 보낸 뒤 연결이 끊긴 경우는 9999 (처리 여부를 알 수 없음)
 * - 응답 전에 클라이언트가 먼저 끊어 난 연결 오류(AccessLogFilter가 표시함) → WARN 1줄 (스택 없음). 받을 상대가 없어 응답은 아래와 같게 둠
 * - 그 밖 5xx ResponseStatusException과 그 밖 예외 → 500·9999, extraMessage = 예외 문구 ex.getMessage() (starter RestErrorHandler.exception과 같음), ERROR 로그 (예외 포함)
 * 오류 코드와 거절 사유는 요청 속성에 적어 접근 로그(AccessLogFilter)가 씀. 사유는 응답에 넣지 않음.
 * 하위 서비스가 돌려준 응답은 예외가 아니므로 여기를 거치지 않고 그대로 전달됨.
 */
@Slf4j
@Component
@Order(-2)
@RequiredArgsConstructor
public class GatewayErrorWebExceptionHandler implements ErrorWebExceptionHandler {

    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }

        // 이 안에서 찍는 로그의 [traceId] 칸을 채움. 필터의 Reactor Context는 여기서 보이지 않아 요청 속성에서 읽음
        try (MDC.MDCCloseable ignored = MDC.putCloseable(RequestAttributes.TRACE_ID_MDC_KEY,
                exchange.getAttribute(RequestAttributes.TRACE_ID))) {
            return _handleError(exchange, ex);
        }
    }

    private Mono<Void> _handleError(ServerWebExchange exchange, Throwable ex) {
        ServerHttpRequest request = exchange.getRequest();
        if (ex instanceof DomainException) {
            DomainException domainException = (DomainException) ex;
            ErrorInfo errorInfo = domainException.getErrorInfo();
            String reason = FailureReasonException.reasonOf(domainException);
            if (reason != null) {
                exchange.getAttributes().put(RequestAttributes.FAILURE_REASON, reason);
            }
            // 요청 본문·헤더 값(토큰 포함)은 기록하지 않고 메서드·경로·코드만 남김
            if (errorInfo.getHttpStatus().is5xxServerError()) {
                log.error("게이트웨이 오류 method={} path={} errorCode={}",
                        request.getMethod(), request.getPath().value(), errorInfo.getCode(), ex);
            } else {
                log.warn("요청 거절 method={} path={} errorCode={}",
                        request.getMethod(), request.getPath().value(), errorInfo.getCode());
            }
            return _domainException(exchange, domainException, errorInfo.getHttpStatus().value());
        }

        if (ex instanceof ServerWebInputException) {
            return _handleError(exchange, _inputError((ServerWebInputException) ex));
        }

        if (ex instanceof ResponseStatusException && ((ResponseStatusException) ex).getStatusCode().is4xxClientError()) {
            int originalStatus = ((ResponseStatusException) ex).getStatusCode().value();
            if (originalStatus == HttpStatus.NOT_FOUND.value()) {
                return _domainException(exchange, new DomainException(ErrorInfo.ERROR_1003), originalStatus);
            }
            // 요청 본문·헤더 값은 기록하지 않음. 프레임워크가 거절한 요청이라 스택 없이 한 줄만 남김
            log.warn("요청 거절 method={} path={} status={}", request.getMethod(), request.getPath().value(), originalStatus);
            // 1009는 ErrorInfo의 상태(대표값 400) 대신 원래 4xx 상태로 응답함
            return _domainException(exchange, new DomainException(ErrorInfo.ERROR_1009), originalStatus);
        }

        ErrorInfo downstreamError = _downstreamError(ex);
        if (downstreamError != null) {
            log.error("대상 서비스 호출 실패 method={} path={} errorCode={}",
                    request.getMethod(), request.getPath().value(), downstreamError.getCode(), ex);
            return _domainException(exchange, new DomainException(downstreamError), downstreamError.getHttpStatus().value());
        }

        if (exchange.getAttribute(RequestAttributes.CLIENT_DISCONNECTED) != null) {
            // 게이트웨이 고장이 아니므로 ERROR 건수에 섞이지 않게 함
            log.warn("클라이언트가 먼저 끊음 method={} path={}", request.getMethod(), request.getPath().value());
            return _exception(exchange, ex);
        }

        // 요청 본문·헤더 값(토큰 포함)은 기록하지 않고 메서드·경로만 남김
        log.error("게이트웨이 내부 오류 method={} path={}", request.getMethod(), request.getPath().value(), ex);
        return _exception(exchange, ex);
    }

    /** 입력 오류의 코드와 문구 (starter RestErrorHandler의 같은 경우와 같음). 예외 문구에는 입력한 값이 있을 수 있어 칸 이름만 씀 */
    private DomainException _inputError(ServerWebInputException ex) {
        if (ex instanceof MissingRequestValueException) {
            return new DomainException(ErrorInfo.ERROR_0001, ((MissingRequestValueException) ex).getName());
        }
        if (ex.getCause() instanceof TypeMismatchException) {
            MethodParameter parameter = ex.getMethodParameter();
            String name = parameter == null ? null : parameter.getParameterName();
            return new DomainException(ErrorInfo.ERROR_0003, name == null ? "칸 형식 오류" : "칸 형식 오류 - " + name);
        }
        String field = _unreadableField(ex.getCause());
        return new DomainException(ErrorInfo.ERROR_0003, field == null ? "본문 형식 오류" : "본문 형식 오류 - " + field);
    }

    /** 읽지 못한 본문의 칸 이름. 알 수 없으면(JSON이 깨졌거나 본문이 없음) null */
    private String _unreadableField(Throwable cause) {
        if (cause == null || !(cause.getCause() instanceof JsonMappingException)) {
            return null;
        }
        List<JsonMappingException.Reference> path = ((JsonMappingException) cause.getCause()).getPath();
        return path.isEmpty() ? null : path.get(path.size() - 1).getFieldName();
    }

    /** 하위 서비스에 연결하지 못했거나 응답 시간이 지난 예외의 오류 코드. 아니면 null. */
    private ErrorInfo _downstreamError(Throwable ex) {
        if (ex instanceof ConnectException || ex instanceof NoRouteToHostException || ex instanceof UnknownHostException) {
            return ErrorInfo.ERROR_1005;
        }
        if (ex instanceof ResponseStatusException
                && ((ResponseStatusException) ex).getStatusCode().value() == HttpStatus.GATEWAY_TIMEOUT.value()) {
            return ErrorInfo.ERROR_1006;
        }
        return null;
    }

    private Mono<Void> _domainException(ServerWebExchange exchange, DomainException ex, int status) {
        ErrorDto errorMessage = new ErrorDto();
        errorMessage.setErrorCode(ex.getErrorInfo().getCode());
        errorMessage.setErrorMessage(ex.getErrorInfo().getMessage());
        errorMessage.setExtraMessage(ex.getMessage());

        return _writeError(exchange, status, errorMessage);
    }

    /** 처리하지 않은 예외 = 9999. starter RestErrorHandler.exception과 같게 extraMessage = 예외 문구 (없으면 null). */
    private Mono<Void> _exception(ServerWebExchange exchange, Throwable ex) {
        ErrorInfo errorInfo = ErrorInfo.ERROR_9999;

        ErrorDto errorMessage = new ErrorDto();
        errorMessage.setErrorCode(errorInfo.getCode());
        errorMessage.setErrorMessage(errorInfo.getMessage());
        errorMessage.setExtraMessage(ex.getMessage());

        return _writeError(exchange, errorInfo.getHttpStatus().value(), errorMessage);
    }

    private Mono<Void> _writeError(ServerWebExchange exchange, int status, ErrorDto errorMessage) {
        exchange.getAttributes().put(RequestAttributes.ERROR_CODE, errorMessage.getErrorCode());

        byte[] body;
        try {
            body = objectMapper.writeValueAsBytes(ApiResponse.error(errorMessage));
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }

        ServerHttpResponse response = exchange.getResponse();
        // 하위 응답 헤더만 받고 실패하면 하위의 본문 관련 헤더(Content-Encoding 등)가 이미 들어 있을 수 있음 → 오류 본문과 맞지 않으므로 지움
        response.getHeaders().clearContentHeaders();
        response.getHeaders().remove(HttpHeaders.TRANSFER_ENCODING);
        response.setStatusCode(HttpStatusCode.valueOf(status));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().setContentLength(body.length);
        DataBuffer buffer = response.bufferFactory().wrap(body);
        return response.writeWith(Mono.just(buffer));
    }
}
