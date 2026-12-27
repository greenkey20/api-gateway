package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.ports.in.AuthenticationUseCase;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.exception.FailureReasonException;
import com.tradegene.api_gateway.web.RequestAttributes;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * 관리 API 인증 (ADR-010): 게이트웨이가 직접 처리하는 /api/** 가운데 로그인만 빼고 common Bearer 토큰이 있어야 함.
 * gateway.admin.enabled=true일 때만 만들어짐 (전달 라우트의 인증은 JwtAuthenticationFilter가 따로 함).
 * - 토큰도 쿠키도 없음, Authorization이 "Bearer 토큰" 모양이 아니거나 둘 이상, 검증 실패 → 401·1001
 * - 유효한 auth 토큰이나 게이트웨이 토큰, Authorization 없이 업무 쿠키나 웹 세션 쿠키만 있음 → 403·1002
 *   (쿠키는 다른 웹 페이지가 시킨 요청에도 붙으므로 관리 API에서는 받지 않음)
 * - 통과 → 토큰의 로그인 아이디를 Reactor Context에 넣음. employee_number 헤더는 보지 않음
 * 경로는 컨트롤러 매핑과 같은 PathPattern으로 비교함 → 퍼센트 인코딩이나 세미콜론으로 다르게 적어도 같은 경로로 봄.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "gateway.admin.enabled", havingValue = "true")
public class AdminAuthenticationFilter implements WebFilter, Ordered {

    // CORS 필터(CorsConfig) 바로 뒤
    private static final int ORDER = Ordered.LOWEST_PRECEDENCE;

    private static final PathPattern ADMIN_PATH = PathPatternParser.defaultInstance.parse("/api/**");

    // 토큰을 받기 전에 부르는 API (UserController)
    private static final PathPattern LOGIN_PATH = PathPatternParser.defaultInstance.parse("/api/user/login");

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthenticationUseCase authenticationUseCase;
    private final WebSessionCookieResolver webSessionCookieResolver;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        PathContainer path = exchange.getRequest().getPath().pathWithinApplication();
        if (!ADMIN_PATH.matches(path) || LOGIN_PATH.matches(path)) {
            return chain.filter(exchange);
        }
        // 토큰 고르기에서 던진 예외도 오류 신호가 되게 defer 안에서 부름
        return Mono.defer(() -> {
                    String token = _resolveToken(exchange.getRequest());
                    AuthenticationVerifyUseCaseInput useCaseInput = _setVerifyUseCaseInput(token);
                    return authenticationUseCase.verify(useCaseInput);
                })
                // 검증 결과가 비어 있으면 통과시키지 않음 (fail closed)
                .switchIfEmpty(Mono.error(() -> _rejected(ErrorInfo.ERROR_1001, Code.AUTHENTICATION_FAILURE_VERIFICATION_ERROR)))
                .doOnNext(this::_validIssuer)
                // 접근 로그의 userId 칸
                .doOnNext(output -> exchange.getAttributes().put(RequestAttributes.USER_ID, output.getUserId()))
                .flatMap(output -> chain.filter(exchange)
                        .contextWrite(context -> context.put(RequestAttributes.EMPLOYEE_NUMBER, output.getEmployeeNumber())));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    private String _resolveToken(ServerHttpRequest request) {
        List<String> authorizations = request.getHeaders().get(HttpHeaders.AUTHORIZATION);
        if (authorizations == null) {
            throw _hasCredentialCookie(request)
                    ? _rejected(ErrorInfo.ERROR_1002, Code.AUTHENTICATION_FAILURE_TOKEN_MISSING)
                    : _rejected(ErrorInfo.ERROR_1001, Code.AUTHENTICATION_FAILURE_TOKEN_MISSING);
        }
        if (authorizations.size() != 1) {
            throw _rejected(ErrorInfo.ERROR_1001, Code.AUTHENTICATION_FAILURE_CREDENTIAL_DUPLICATED);
        }
        String value = authorizations.get(0);
        if (value == null || !value.startsWith(BEARER_PREFIX) || value.length() == BEARER_PREFIX.length()) {
            throw _rejected(ErrorInfo.ERROR_1001, Code.AUTHENTICATION_FAILURE_AUTHORIZATION_INVALID);
        }
        return value.substring(BEARER_PREFIX.length());
    }

    /** 업무 화면에서 쓰는 토큰 쿠키나 웹 세션 쿠키가 있는지. 유효한지는 보지 않음 */
    private boolean _hasCredentialCookie(ServerHttpRequest request) {
        return request.getCookies().keySet().stream()
                .anyMatch(name -> JwtAuthenticationFilter.CREDENTIAL_COOKIES.contains(name) || webSessionCookieResolver.isSessionCookie(name));
    }

    private void _validIssuer(AuthenticationVerifyUseCaseOutput output) {
        if (!Code.TOKEN_SOURCE_COMMON.equals(output.getIssuer())) {
            throw _rejected(ErrorInfo.ERROR_1002, Code.AUTHENTICATION_FAILURE_ISSUER_INVALID);
        }
    }

    private AuthenticationVerifyUseCaseInput _setVerifyUseCaseInput(String token) {
        AuthenticationVerifyUseCaseInput input = new AuthenticationVerifyUseCaseInput();
        input.setToken(token);
        input.setSource(Code.TOKEN_SOURCE_BEARER);
        return input;
    }

    /** 응답은 사유와 관계없이 같고, 사유 코드는 접근 로그에만 남음 */
    private DomainException _rejected(ErrorInfo errorInfo, String failureCode) {
        DomainException exception = new DomainException(errorInfo);
        exception.initCause(new FailureReasonException(failureCode));
        return exception;
    }
}
