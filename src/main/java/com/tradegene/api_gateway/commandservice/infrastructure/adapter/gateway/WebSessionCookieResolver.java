package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.domain.code.AuthenticationFailureCode;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.exception.FailureReasonException;
import org.springframework.http.HttpCookie;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 요청 쿠키에서 웹 세션 쿠키(NextAuth)를 찾아 토큰 1개로 이음 (ADR-035 4-2절). 해독은 AuthenticationDomainService가 함.
 * - 이름 = next-auth.session-token(http)·__Secure-next-auth.session-token(https). 값이 크면 NextAuth가 .0, .1 …로 나눔
 * - 세션 쿠키로 보이는데 규칙과 다르면 거절함 (다른 쿠키로 넘어가지 않음).
 *   마지막 조각이 빠진 것은 여기서 알 수 없고 해독에서 거절됨
 */
@Component
public class WebSessionCookieResolver {

    // 조각은 5개까지 (.0 ~ .4). 요청 헤더 한도(server.max-http-request-header-size)와 함께 정한 값
    private static final Pattern NAME = Pattern.compile("((?:__Secure-)?next-auth\\.session-token)(?:\\.([0-4]))?");

    // 이름 뒤에 점이 이어지면 번호가 틀려도 세션 쿠키로 봄 → 거절하고, 하위로 보내지 않음
    private static final Pattern NAME_FAMILY = Pattern.compile("(?:__Secure-)?next-auth\\.session-token(?:\\..*)?");

    /** 하위로 보내지 않을 쿠키인지. */
    public boolean isSessionCookie(String name) {
        return NAME_FAMILY.matcher(name).matches();
    }

    /** 세션 쿠키가 없으면 null, 규칙과 다르면 인증 실패(1001). */
    public String resolve(MultiValueMap<String, HttpCookie> cookies) {
        String baseName = null;
        String whole = null;
        TreeMap<Integer, String> chunks = new TreeMap<>();
        for (Map.Entry<String, List<HttpCookie>> entry : cookies.entrySet()) {
            if (!isSessionCookie(entry.getKey())) {
                continue;
            }
            Matcher matcher = NAME.matcher(entry.getKey());
            if (!matcher.matches()) {
                throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
            }
            // 같은 이름이 둘 이상이거나 http·https 이름이 함께 오면 어느 쪽을 믿을지 알 수 없음
            if (entry.getValue().size() != 1 || (baseName != null && !baseName.equals(matcher.group(1)))) {
                throw _authenticationFailed(AuthenticationFailureCode.CREDENTIAL_DUPLICATED);
            }
            baseName = matcher.group(1);
            String value = entry.getValue().get(0).getValue();
            if (value.isEmpty()) {
                throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
            }
            if (matcher.group(2) == null) {
                whole = value;
            } else {
                chunks.put(Integer.valueOf(matcher.group(2)), value);
            }
        }
        if (chunks.isEmpty()) {
            return whole;
        }
        if (whole != null) {
            throw _authenticationFailed(AuthenticationFailureCode.CREDENTIAL_DUPLICATED);
        }
        // 번호는 0부터 빠짐없이 이어져야 함
        if (chunks.lastKey() != chunks.size() - 1) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
        }
        return String.join("", chunks.values());
    }

    private DomainException _authenticationFailed(AuthenticationFailureCode failureCode) {
        DomainException exception = new DomainException(ErrorInfo.ERROR_1001);
        exception.initCause(new FailureReasonException(failureCode.name()));
        return exception;
    }
}
