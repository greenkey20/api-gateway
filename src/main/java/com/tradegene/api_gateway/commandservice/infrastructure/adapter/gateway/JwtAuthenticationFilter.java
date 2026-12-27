package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.ports.in.AuthenticationUseCase;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.exception.FailureReasonException;
import com.tradegene.api_gateway.utils.CommonUtil;
import com.tradegene.api_gateway.web.RequestAttributes;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 전달 라우트 인증 필터 (ADR-028): 모든 라우트에 걸리고 예약 경로 필터 바로 뒤에 실행됨. 인증을 생략하는 경로는 없음.
 * 1. 자격 증명 출처 (ADR-011 4절): Authorization이 있으면 그 헤더 1개·"Bearer " 접두·빈 값 아님일 때만 그 토큰을 씀
 *    (아니면 거절, 쿠키로 내려가지 않음, 발급처는 검증 쪽이 토큰 헤더 alg로 고름). 없으면 웹 세션 쿠키를 보고(ADR-035, 틀리면 거절),
 *    그것도 없으면 test_token(common)·jwt_token(auth) 쿠키 중
 *    하나만, 그것도 1개만 있을 때 그 발급처 토큰으로 씀.
 *    test_token·jwt_token 함께, 같은 이름 쿠키·Authorization 중복, 이름 모를 쿠키만, 아무것도 없음 → 거절
 * 2. 검증 = AuthenticationUseCase (common HS512·auth HS256·게이트웨이 HS384·웹 세션 JWE)
 * 3. 로그인 아이디 없이 통과한 신원(auth 토큰)과 사용자 ID가 없는 신원은 거절 (로그인 아이디 조회 전, 아래 _validIdentity)
 * 4. 통과하면 하위 요청에서 user_id·employee_number를 모두 지우고 검증 값 1개씩 넣음, entity_id·portfolio_id는 그대로 둠,
 *    Authorization과 test_token·jwt_token·웹 세션 쿠키(조각 포함)를 지움 (다른 쿠키는 프레임워크 쿠키 파싱 결과로 Cookie 헤더를 다시 만들어 남김).
 *    접속 IP를 꾸밀 수 있는 HTTP_CLIENT_IP를 지우고, Connection은 Upgrade만 남김 (신원 헤더와 trace_id가 전달 중에 지워지지 않게 함)
 * 5. 세션 쿠키로 온 변경 요청(POST)과 웹소켓은 Origin이 있어야 함. 없으면 403·1002 (ADR-038)
 * 그 밖의 실패는 모두 DomainException(ERROR_1001) 오류 신호 → 전역 예외 처리기가 401로 응답, 하위 호출 없음.
 * 실패 사유는 코드(Code.AUTHENTICATION_FAILURE_…)로 접근 로그에만 남기고 응답에는 넣지 않음.
 */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {

    // ReservedPathFilter(HIGHEST_PRECEDENCE) 뒤. +1은 BlockHoundDetectionTest 테스트 필터, +5는 RouteDeadlineFilter, +20·+30은 P4 권한·사용량 제한 자리 (ADR-028)
    private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    private static final String BEARER_PREFIX = "Bearer ";

    // common 발급 토큰 쿠키
    private static final String COMMON_TOKEN_COOKIE = "test_token";

    // auth 발급 토큰 쿠키
    private static final String AUTH_TOKEN_COOKIE = "jwt_token";

    private static final Set<String> CREDENTIAL_COOKIES = Set.of(COMMON_TOKEN_COOKIE, AUTH_TOKEN_COOKIE);

    // 신원 헤더 (기존 MSA와의 약속, CLAUDE.md 4절)
    private static final String USER_ID_HEADER = "user_id";

    private static final String EMPLOYEE_NUMBER_HEADER = "employee_number";

    // common과 auth가 로그인 이력의 접속 IP로 저장하는 헤더
    private static final String CLIENT_IP_HEADER = "HTTP_CLIENT_IP";

    private final AuthenticationUseCase authenticationUseCase;
    private final WebSessionCookieResolver webSessionCookieResolver;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 토큰 고르기에서 던진 예외도 오류 신호가 되게 defer 안에서 부름
        return Mono.defer(() -> authenticationUseCase.verify(_resolveCredential(exchange.getRequest())))
                // 검증 결과가 비어 있으면 통과시키지 않음 (fail closed)
                .switchIfEmpty(Mono.error(() -> _authenticationFailed(Code.AUTHENTICATION_FAILURE_VERIFICATION_ERROR)))
                .doOnNext(this::_validIdentity)
                // 접근 로그의 userId 칸
                .doOnNext(output -> exchange.getAttributes().put(RequestAttributes.USER_ID, output.getUserId()))
                .flatMap(output -> chain.filter(_setForwardExchange(exchange, output)));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    private AuthenticationVerifyUseCaseInput _resolveCredential(ServerHttpRequest request) {
        List<String> authorizations = request.getHeaders().get(HttpHeaders.AUTHORIZATION);
        if (authorizations != null) {
            // Authorization이 있으면 이 헤더만 봄 → 형식이 틀려도 쿠키로 내려가지 않음
            if (authorizations.size() != 1) {
                throw _authenticationFailed(Code.AUTHENTICATION_FAILURE_CREDENTIAL_DUPLICATED);
            }
            String value = authorizations.get(0);
            if (value == null || !value.startsWith(BEARER_PREFIX) || value.length() == BEARER_PREFIX.length()) {
                throw _authenticationFailed(Code.AUTHENTICATION_FAILURE_AUTHORIZATION_INVALID);
            }
            return _setVerifyUseCaseInput(value.substring(BEARER_PREFIX.length()), Code.TOKEN_SOURCE_BEARER);
        }

        MultiValueMap<String, HttpCookie> cookies = request.getCookies();
        // 세션 쿠키가 있으면 이 쿠키만 봄 → 틀려도 test_token·jwt_token으로 내려가지 않음
        String sessionToken = webSessionCookieResolver.resolve(cookies);
        if (sessionToken != null) {
            _validOrigin(request);
            return _setVerifyUseCaseInput(sessionToken, Code.TOKEN_SOURCE_SESSION);
        }
        List<HttpCookie> commonTokens = cookies.get(COMMON_TOKEN_COOKIE);
        List<HttpCookie> authTokens = cookies.get(AUTH_TOKEN_COOKIE);
        boolean hasCommon = commonTokens != null && !commonTokens.isEmpty();
        boolean hasAuth = authTokens != null && !authTokens.isEmpty();
        // 두 쿠키 함께·둘 다 없음(이름 모를 쿠키만 포함)은 거절
        if (hasCommon == hasAuth) {
            throw _authenticationFailed(hasCommon
                    ? Code.AUTHENTICATION_FAILURE_CREDENTIAL_DUPLICATED : Code.AUTHENTICATION_FAILURE_TOKEN_MISSING);
        }
        // 같은 이름 쿠키가 여러 개면 거절
        List<HttpCookie> tokens = hasCommon ? commonTokens : authTokens;
        if (tokens.size() != 1) {
            throw _authenticationFailed(Code.AUTHENTICATION_FAILURE_CREDENTIAL_DUPLICATED);
        }
        return _setVerifyUseCaseInput(tokens.get(0).getValue(), hasCommon ? Code.TOKEN_SOURCE_COMMON : Code.TOKEN_SOURCE_AUTH);
    }

    /**
     * 브라우저는 다른 웹 페이지가 시킨 요청에도 쿠키를 붙임 → 세션 쿠키로 온 변경 요청과 웹소켓은 어느 화면에서 왔는지(Origin) 알 수 있어야 함.
     * 허용하지 않은 Origin은 앞의 CorsWebFilter가 이미 거절했으므로 여기서는 없는 경우만 봄 (ADR-038)
     */
    private void _validOrigin(ServerHttpRequest request) {
        boolean readOnly = HttpMethod.GET.equals(request.getMethod()) || HttpMethod.HEAD.equals(request.getMethod());
        // WebsocketRoutingFilter가 웹소켓으로 넘기는 조건과 같음
        boolean webSocket = "websocket".equalsIgnoreCase(request.getHeaders().getUpgrade());
        if (readOnly && !webSocket) {
            return;
        }
        String origin = request.getHeaders().getOrigin();
        if (CommonUtil.isNullOrBlank(origin)) {
            DomainException exception = new DomainException(ErrorInfo.ERROR_1002);
            exception.initCause(new FailureReasonException(Code.AUTHENTICATION_FAILURE_ORIGIN_MISSING));
            throw exception;
        }
    }

    private AuthenticationVerifyUseCaseInput _setVerifyUseCaseInput(String token, String source) {
        AuthenticationVerifyUseCaseInput input = new AuthenticationVerifyUseCaseInput();
        input.setToken(token);
        input.setSource(source);
        return input;
    }

    /**
     * 로그인 아이디가 없는 신원(검증을 통과한 auth 토큰)은 하위로 보내지 않음 (employee_number를 비우거나 대체값으로 채우지 않음).
     * 사용자 ID가 없으면 user_id 헤더에 글자 null이 들어가 하위 서비스가 0으로 읽으므로 함께 거절함.
     * P3-3에서 이 자리를 로그인 아이디 조회(common-query detail-all)로 로그인 아이디를 채우는 단계로 바꿈
     */
    private void _validIdentity(AuthenticationVerifyUseCaseOutput output) {
        if (output.getEmployeeNumber() == null) {
            throw _authenticationFailed(Code.AUTHENTICATION_FAILURE_EMPLOYEE_NUMBER_MISSING);
        }
        if (output.getUserId() == null) {
            throw _authenticationFailed(Code.AUTHENTICATION_FAILURE_CLAIM_INVALID);
        }
    }

    /** 응답은 사유와 관계없이 같고, 사유 코드는 접근 로그에만 남음 */
    private DomainException _authenticationFailed(String failureCode) {
        DomainException exception = new DomainException(ErrorInfo.ERROR_1001);
        exception.initCause(new FailureReasonException(failureCode));
        return exception;
    }

    private ServerWebExchange _setForwardExchange(ServerWebExchange exchange, AuthenticationVerifyUseCaseOutput output) {
        String forwardCookie = _setForwardCookie(exchange.getRequest().getCookies());
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(HttpHeaders.AUTHORIZATION);
                    headers.remove(HttpHeaders.COOKIE);
                    if (forwardCookie != null) {
                        headers.set(HttpHeaders.COOKIE, forwardCookie);
                    }
                    // 이름 비교는 대소문자를 가리지 않음 → USER_ID 같은 변형·중복도 모두 지워짐
                    headers.remove(USER_ID_HEADER);
                    headers.remove(EMPLOYEE_NUMBER_HEADER);
                    headers.set(USER_ID_HEADER, String.valueOf(output.getUserId()));
                    headers.set(EMPLOYEE_NUMBER_HEADER, output.getEmployeeNumber());
                    headers.remove(CLIENT_IP_HEADER);
                    _setForwardConnection(headers);
                })
                .build();
        return exchange.mutate().request(request).build();
    }

    /**
     * 뒤에서 RemoveHopByHopHeadersFilter가 Connection에 적힌 이름의 헤더를 모두 지움 → 신원 헤더와 trace_id가 지워지지 않게 값을 비움.
     * 지울 이름을 골라내지 않고 웹소켓 연결에 필요한 Upgrade만 남김. Connection 자체는 원래 하위로 가지 않음
     */
    private void _setForwardConnection(HttpHeaders headers) {
        boolean upgrade = headers.getConnection().stream().anyMatch(HttpHeaders.UPGRADE::equalsIgnoreCase);
        headers.remove(HttpHeaders.CONNECTION);
        if (upgrade) {
            headers.set(HttpHeaders.CONNECTION, HttpHeaders.UPGRADE);
        }
    }

    /**
     * 하위로 보낼 Cookie 헤더 값: 토큰을 고를 때 쓴 것과 같은 파싱 결과(request.getCookies())에서 test_token·jwt_token·웹 세션 쿠키를 빼고
     * 나머지를 "name=value; …" 한 줄로 다시 만듦. 원문을 따로 나누지 않음 → 파서와 제거 기준이 어긋나 토큰이 하위로 새지 않음.
     * 파서가 버린 잘못된 조각은 하위로 보내지 않음. 이름이 다른 쿠키 사이 순서는 유지하지 않음 (같은 이름끼리 순서는 유지). 남는 쿠키가 없으면 null
     */
    private String _setForwardCookie(MultiValueMap<String, HttpCookie> cookies) {
        List<String> kept = new ArrayList<>();
        cookies.forEach((name, values) -> {
            if (!CREDENTIAL_COOKIES.contains(name) && !webSessionCookieResolver.isSessionCookie(name)) {
                values.forEach(cookie -> kept.add(cookie.getName() + "=" + cookie.getValue()));
            }
        });
        return kept.isEmpty() ? null : String.join("; ", kept);
    }
}
