package com.tradegene.api_gateway.commandservice.domain.service;

import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * common 발급 JWT 검증 (HS512, 클레임 sub = 사번·userId = 사용자 ID 문자열).
 * 서명·알고리즘(HS512만)·zip 거절·만료(시각 오차 0)는 JwtParser(JwtConfig)가, exp 필수·iss 없음·sub·userId 모양은 이 클래스가 봄.
 * 실패는 사유와 관계없이 DomainException(ERROR_1001) 하나로 끝냄 → 응답·예외 문구에 토큰·클레임·라이브러리 예외 문구를 넣지 않음.
 */
@Component
@RequiredArgsConstructor
public class AuthenticationDomainService {

    private static final String CLAIM_USER_ID = "userId";

    private static final Pattern DIGITS = Pattern.compile("[0-9]+");

    private final JwtParser commonJwtParser;

    public AuthenticationVerifyDomainServiceOutput verify(AuthenticationVerifyDomainServiceInput input) {
        /* =================================================================
         * 1. 입력값 검증
         * ================================================================= */
        _checkVerifyInput(input);

        /* =================================================================
         * 3. 거래정합성 검증 (서명·알고리즘·만료, 클레임)
         * ================================================================= */
        Claims claims = _parseClaims(input.getToken());
        _validClaims(claims);

        /* =================================================================
         * 5. 출력값 조립
         * ================================================================= */
        return _setVerifyDomainServiceOutput(claims);
    }

    // 토큰이 없거나 비어 있으면 인증 실패 (필수 누락 0001이 아니라 인증 실패 1001로 통일)
    private void _checkVerifyInput(AuthenticationVerifyDomainServiceInput input) {
        if (input == null || input.getToken() == null || input.getToken().isBlank()) {
            throw new DomainException(ErrorInfo.ERROR_1001);
        }
    }

    // 라이브러리 예외(JwtException·IllegalArgumentException 등)와 신뢰할 수 없는 입력을 읽다 난 그 밖 런타임 예외는 모두 1001.
    // 원인 예외 문구에는 토큰 헤더·클레임이 들어갈 수 있어 넘기지 않음
    private Claims _parseClaims(String token) {
        try {
            return commonJwtParser.parseClaimsJws(token).getBody();
        } catch (RuntimeException e) {
            throw new DomainException(ErrorInfo.ERROR_1001);
        }
    }

    private void _validClaims(Claims claims) {
        // exp 필수: jjwt 0.11.5는 exp가 없으면 만료 검사를 건너뛰고 통과시킴
        if (claims.get(Claims.EXPIRATION) == null) {
            throw new DomainException(ErrorInfo.ERROR_1001);
        }
        // iss는 auth 발급 토큰에만 있음 → common 토큰으로 받지 않음
        if (claims.containsKey(Claims.ISSUER)) {
            throw new DomainException(ErrorInfo.ERROR_1001);
        }
        if (!_isValidSubject(claims.get(Claims.SUBJECT))) {
            throw new DomainException(ErrorInfo.ERROR_1001);
        }
        if (_parseUserId(claims.get(CLAIM_USER_ID)) == null) {
            throw new DomainException(ErrorInfo.ERROR_1001);
        }
    }

    // sub = 사번 → 하위 헤더 값으로 쓰므로 문자열이고 비어 있지 않으며 제어 문자(CR·LF 등)가 없어야 함
    private boolean _isValidSubject(Object subject) {
        if (!(subject instanceof String value) || value.isBlank()) {
            return false;
        }
        return value.chars().noneMatch(Character::isISOControl);
    }

    // userId = 숫자만 든 문자열, long 범위, 0보다 큼. 아니면 null
    private Long _parseUserId(Object userId) {
        if (!(userId instanceof String value) || !DIGITS.matcher(value).matches()) {
            return null;
        }
        long parsed;
        try {
            parsed = Long.parseLong(value);
        } catch (NumberFormatException e) {
            return null;
        }
        return parsed > 0 ? parsed : null;
    }

    private AuthenticationVerifyDomainServiceOutput _setVerifyDomainServiceOutput(Claims claims) {
        AuthenticationVerifyDomainServiceOutput output = new AuthenticationVerifyDomainServiceOutput();
        output.setUserId(_parseUserId(claims.get(CLAIM_USER_ID)));
        output.setEmployeeNumber((String) claims.get(Claims.SUBJECT));
        return output;
    }
}
