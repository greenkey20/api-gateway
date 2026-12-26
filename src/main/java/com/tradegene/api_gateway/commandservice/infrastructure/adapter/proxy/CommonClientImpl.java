package com.tradegene.api_gateway.commandservice.infrastructure.adapter.proxy;

import com.fasterxml.jackson.databind.JsonNode;
import com.tradegene.api_gateway.commandservice.application.dto.CommonLoginResponse;
import com.tradegene.api_gateway.commandservice.application.ports.out.CommonClient;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.CommonLoginRequest;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.web.RequestAttributes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;

/**
 * common 호출 (WebClient). 자동 재전송은 HttpClientConfig에서 끔.
 * - 성공 = HTTP 200이고 본문 status가 success이고 test_token 쿠키가 비어 있지 않은 값으로 정확히 1개
 * - 거절(1001) = HTTP 400이고 본문 errorCode가 0002 (없는 로그인 아이디·비밀번호 오류·횟수 초과·사용 정지)
 * - 그 밖의 응답·연결 실패·읽을 수 없는 본문 = 1005, 본문을 다 읽을 때까지 시간 제한을 넘으면 1006
 * trace_id는 Reactor Context(TraceIdFilter)에서 읽어 같은 이름의 헤더로 보냄. 없으면 만들지 않고 헤더를 뺌.
 * common의 오류 문구·비밀번호·토큰은 예외 문구와 로그에 넣지 않음.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommonClientImpl implements CommonClient {

    private static final String LOGIN_PATH = "/api/user/login";

    // common이 이 헤더 값을 로그인 이력의 접속 IP로 저장함 (기존 화면과 같은 헤더).
    // X-Forwarded-For는 starter의 ForwardedHeaderFilter가 감춰 common이 읽지 못함
    private static final String CLIENT_IP_HEADER = "HTTP_CLIENT_IP";

    private static final String LDAP_LOGIN_NO = "N";

    private static final String COMMON_TOKEN_COOKIE = "test_token";

    private static final String STATUS_SUCCESS = "success";

    // common이 로그인을 거절할 때의 오류 코드 (starter ErrorInfo.ERROR_0002)
    private static final String LOGIN_REJECTED_CODE = "0002";

    private final WebClient commonWebClient;

    @Value("${gateway.common.timeout}")
    private Duration timeout;

    @Override
    public Mono<CommonLoginResponse> login(String userDefinedField, String password, String loginIpAddress) {
        return Mono.deferContextual(context -> _login(userDefinedField, password, loginIpAddress,
                context.getOrDefault(RequestAttributes.TRACE_ID, null)));
    }

    private Mono<CommonLoginResponse> _login(String userDefinedField, String password, String loginIpAddress, String traceId) {
        return commonWebClient.post()
                .uri(LOGIN_PATH)
                .headers(headers -> {
                    if (loginIpAddress != null) {
                        headers.set(CLIENT_IP_HEADER, loginIpAddress);
                    }
                    if (traceId != null) {
                        headers.set(RequestAttributes.TRACE_ID_HEADER, traceId);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(_setLoginRequest(userDefinedField, password))
                .exchangeToMono(response -> _readLoginResponse(response, traceId))
                // 연결부터 본문 끝까지 전체 시간
                .timeout(timeout)
                .onErrorMap(ex -> _toDomainException(ex, traceId));
    }

    private CommonLoginRequest _setLoginRequest(String userDefinedField, String password) {
        CommonLoginRequest request = new CommonLoginRequest();
        request.setUserDefinedField(userDefinedField);
        request.setPassword(password);
        request.setLdapLoginYn(LDAP_LOGIN_NO);
        return request;
    }

    private Mono<CommonLoginResponse> _readLoginResponse(ClientResponse response, String traceId) {
        return response.bodyToMono(JsonNode.class)
                .map(body -> _setLoginResponse(response, body, traceId))
                // 본문이 없는 응답은 성공으로 보지 않음
                .switchIfEmpty(Mono.error(() -> _unavailable("본문 없음 status=" + response.statusCode().value(), traceId)));
    }

    private CommonLoginResponse _setLoginResponse(ClientResponse response, JsonNode body, String traceId) {
        int status = response.statusCode().value();
        if (status == HttpStatus.BAD_REQUEST.value()
                && LOGIN_REJECTED_CODE.equals(body.path("content").path("errorCode").asText())) {
            throw new DomainException(ErrorInfo.ERROR_1001);
        }
        if (status != HttpStatus.OK.value() || !STATUS_SUCCESS.equals(body.path("status").asText())) {
            throw _unavailable("성공이 아닌 응답 status=" + status, traceId);
        }

        List<String> tokens = _commonTokens(response.headers().header(HttpHeaders.SET_COOKIE));
        if (tokens.size() != 1 || tokens.get(0).isBlank()) {
            throw _unavailable("test_token 쿠키가 1개가 아니거나 비어 있음 count=" + tokens.size(), traceId);
        }

        /* =================================================================
         * DTO 생성
         * ================================================================= */
        CommonLoginResponse loginResponse = new CommonLoginResponse();

        /* =================================================================
         * DTO Setting
         * ================================================================= */
        loginResponse.setToken(tokens.get(0));

        /* =================================================================
         * DTO return
         * ================================================================= */
        return loginResponse;
    }

    /** Set-Cookie 원문에서 test_token 값만 모음. ClientResponse.cookies()는 이름·경로가 같은 쿠키를 하나로 합쳐 중복을 알 수 없음 */
    private List<String> _commonTokens(List<String> setCookieHeaders) {
        String prefix = COMMON_TOKEN_COOKIE + "=";
        return setCookieHeaders.stream()
                .map(header -> header.split(";", 2)[0].trim())
                .filter(pair -> pair.startsWith(prefix))
                .map(pair -> pair.substring(prefix.length()))
                .toList();
    }

    private Throwable _toDomainException(Throwable ex, String traceId) {
        if (ex instanceof DomainException) {
            return ex;
        }
        if (ex instanceof TimeoutException) {
            return new DomainException(ErrorInfo.ERROR_1006);
        }
        // 예외 문구에는 주소·본문 조각이 들어갈 수 있어 종류만 남김
        Throwable cause = ex instanceof WebClientRequestException && ex.getCause() != null ? ex.getCause() : ex;
        return _unavailable("cause=" + cause.getClass().getName(), traceId);
    }

    private DomainException _unavailable(String reason, String traceId) {
        try (MDC.MDCCloseable ignored = MDC.putCloseable(RequestAttributes.TRACE_ID_MDC_KEY, traceId)) {
            log.error("common 로그인 호출 실패 {}", reason);
        }
        return new DomainException(ErrorInfo.ERROR_1005);
    }
}
