package com.tradegene.api_gateway.commandservice.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEDecrypter;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.tradegene.api_gateway.commandservice.domain.code.AuthenticationFailureCode;
import com.tradegene.api_gateway.commandservice.domain.code.TokenSourceCode;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.exception.FailureReasonException;
import com.tradegene.api_gateway.utils.CommonUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.InvalidClaimException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.PrematureJwtException;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.SignatureException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.text.ParseException;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 발급처별 JWT 검증. 출처(TokenSourceCode)가 규칙을 정함: test_token = common, jwt_token = auth,
 * Bearer = 서명 확인 전에 토큰 헤더 alg만 읽어 HS512 → common·HS256 → auth·HS384 → 게이트웨이 (그 밖·읽기 실패 = 거절). 읽은 alg는 경로 선택에만 씀.
 * - common (HS512): 클레임 sub = 로그인 아이디·userId = 사용자 ID 문자열. exp 필수·iss 없음·sub·userId 모양을 이 클래스가 봄
 * - auth (HS256): 클레임 sub = 사용자 ID 문자열·iss. exp 필수·sub 모양을 이 클래스가 보고, iss = 기대 발급자는 authJwtParser가 봄.
 *   로그인 아이디가 토큰에 없어 employeeNumber = null로 돌려줌 (로그인 아이디 조회는 호출하는 쪽 몫)
 * - 게이트웨이 (HS384): 클레임 모양은 common과 같고 iss가 있음. exp 필수·sub·userId 모양을 이 클래스가 보고, iss는 gatewayJwtParser가 봄
 * - 웹 세션 쿠키 (JWE, ADR-035): 내용 user_id = 사용자 ID(숫자)·username = 로그인 아이디. 암호 방식(dir·A256GCM)·zip 거절·만료·내용 모양을 모두 이 클래스가 봄.
 *   만료 = exp와 발급 시각(iat) + 10시간 중 먼저 오는 쪽, 15초까지 허용. 로그인 직후 쿠키의 exp는 30일 뒤라 exp만 보면 화면의 10시간과 맞지 않음
 * 서명·알고리즘 고정·zip 거절·만료(시각 오차 0)는 발급처별 JwtParser(JwtConfig)가 함.
 * 실패는 사유와 관계없이 DomainException(ERROR_1001) 하나로 끝냄 → 응답·예외 문구에 토큰·클레임·라이브러리 예외 문구를 넣지 않음.
 * 사유는 게이트웨이가 정한 코드(AuthenticationFailureCode)만 원인으로 붙임 → 접근 로그용.
 */
@Component
public class AuthenticationDomainService {

    private static final String CLAIM_USER_ID = "userId";

    private static final String HEADER_ALGORITHM = "alg";

    // 웹 세션 쿠키 안의 칸 이름
    private static final String SESSION_USER_ID = "user_id";

    private static final String SESSION_EMPLOYEE_NUMBER = "username";

    // 화면의 session.maxAge와 같은 값 (초). 화면이 바꾸면 함께 바꿈
    private static final long SESSION_MAX_AGE_SECONDS = 36_000;

    // NextAuth가 허용하는 시계 차이와 같은 값 (초)
    private static final long SESSION_CLOCK_SKEW_SECONDS = 15;

    private static final Pattern DIGITS = Pattern.compile("[0-9]+");

    // Bearer 토큰 헤더(JSON) 읽기용. 설정을 바꾸지 않으므로 여러 스레드가 같이 써도 됨.
    // readerFor는 변환기를 만들 때 미리 준비함 → 첫 요청이 겹쳐도 이벤트 루프가 잠금을 기다리지 않음
    private static final ObjectReader HEADER_READER = new ObjectMapper().readerFor(JsonNode.class);

    private final JwtParser commonJwtParser;

    private final JwtParser authJwtParser;

    private final JwtParser gatewayJwtParser;

    private final JWEDecrypter webSessionDecrypter;

    // JwtParser 빈이 발급처마다 하나씩이라 이름으로 골라 받음. lombok @RequiredArgsConstructor는 @Qualifier를 생성자로 옮기지 않아 생성자를 직접 씀
    public AuthenticationDomainService(@Qualifier("commonJwtParser") JwtParser commonJwtParser,
            @Qualifier("authJwtParser") JwtParser authJwtParser,
            @Qualifier("gatewayJwtParser") JwtParser gatewayJwtParser,
            JWEDecrypter webSessionDecrypter) {
        this.commonJwtParser = commonJwtParser;
        this.authJwtParser = authJwtParser;
        this.gatewayJwtParser = gatewayJwtParser;
        this.webSessionDecrypter = webSessionDecrypter;
    }

    public AuthenticationVerifyDomainServiceOutput verify(AuthenticationVerifyDomainServiceInput input) {
        /* =================================================================
         * 1. 입력값 검증
         * ================================================================= */
        _checkVerifyInput(input);

        /* =================================================================
         * 3. 거래정합성 검증 (발급처 고르기, 서명·알고리즘·만료, 클레임) → 5. 출력값 조립
         * ================================================================= */
        return switch (_resolveIssuer(input.getSource(), input.getToken())) {
            case COMMON -> {
                Claims claims = _parseClaims(commonJwtParser, input.getToken());
                _validCommonClaims(claims);
                yield _setCommonVerifyDomainServiceOutput(claims);
            }
            case AUTH -> {
                Claims claims = _parseClaims(authJwtParser, input.getToken());
                _validAuthClaims(claims);
                yield _setAuthVerifyDomainServiceOutput(claims);
            }
            case GATEWAY -> {
                Claims claims = _parseClaims(gatewayJwtParser, input.getToken());
                _validGatewayClaims(claims);
                // 클레임 모양이 common과 같음 (sub = 로그인 아이디, userId)
                yield _setCommonVerifyDomainServiceOutput(claims);
            }
            case SESSION -> {
                Map<String, Object> session = _decryptSession(input.getToken());
                _validSession(session);
                yield _setSessionVerifyDomainServiceOutput(session);
            }
            // 발급처를 고른 뒤에는 나올 수 없는 값
            case BEARER -> throw _authenticationFailed(AuthenticationFailureCode.VERIFICATION_ERROR);
        };
    }

    // 토큰이 없거나 비어 있거나 출처가 없으면 인증 실패 (필수 누락 0001이 아니라 인증 실패 1001로 통일)
    private void _checkVerifyInput(AuthenticationVerifyDomainServiceInput input) {
        if (input == null || CommonUtil.isNullOrBlank(input.getToken())) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MISSING);
        }
        if (input.getSource() == null) {
            throw _authenticationFailed(AuthenticationFailureCode.VERIFICATION_ERROR);
        }
    }

    // 출처 → 발급처 (COMMON·AUTH·GATEWAY·SESSION). Bearer는 토큰 헤더 alg로 고름
    private TokenSourceCode _resolveIssuer(TokenSourceCode source, String token) {
        return switch (source) {
            case COMMON -> TokenSourceCode.COMMON;
            case AUTH -> TokenSourceCode.AUTH;
            case GATEWAY -> TokenSourceCode.GATEWAY;
            case SESSION -> TokenSourceCode.SESSION;
            case BEARER -> _resolveBearerIssuer(_readHeaderAlgorithm(token));
        };
    }

    // HS512 → common, HS256 → auth, HS384 → 게이트웨이, 그 밖(none·RS256 등) → 1001
    private TokenSourceCode _resolveBearerIssuer(String algorithm) {
        if (SignatureAlgorithm.HS512.getValue().equals(algorithm)) {
            return TokenSourceCode.COMMON;
        }
        if (SignatureAlgorithm.HS256.getValue().equals(algorithm)) {
            return TokenSourceCode.AUTH;
        }
        if (SignatureAlgorithm.HS384.getValue().equals(algorithm)) {
            return TokenSourceCode.GATEWAY;
        }
        throw _authenticationFailed(AuthenticationFailureCode.ALGORITHM_NOT_ALLOWED);
    }

    // 서명 확인 전 헤더(첫 세그먼트, Base64URL → JSON 객체)의 alg 문자열. 경로 선택에만 쓰고, 고른 JwtParser가 알고리즘을 다시 강제함.
    // 세그먼트가 없거나 디코딩·JSON 해석에 실패하거나 alg가 문자열이 아니면 1001 (원인 예외 문구는 넘기지 않음)
    private String _readHeaderAlgorithm(String token) {
        int headerEnd = token.indexOf('.');
        if (headerEnd <= 0) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
        }
        JsonNode header;
        try {
            byte[] headerBytes = Base64.getUrlDecoder().decode(token.substring(0, headerEnd));
            header = HEADER_READER.readTree(headerBytes);
        } catch (IOException | RuntimeException e) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
        }
        if (header == null || !header.isObject() || !header.path(HEADER_ALGORITHM).isTextual()) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
        }
        return header.path(HEADER_ALGORITHM).asText();
    }

    // 라이브러리 예외(JwtException·IllegalArgumentException 등)와 신뢰할 수 없는 입력을 읽다 난 그 밖 런타임 예외는 모두 1001.
    // 원인 예외 문구에는 토큰 헤더·클레임이 들어갈 수 있어 넘기지 않음
    private Claims _parseClaims(JwtParser jwtParser, String token) {
        try {
            return jwtParser.parseClaimsJws(token).getBody();
        } catch (RuntimeException e) {
            throw _authenticationFailed(_failureCode(e));
        }
    }

    // 원인 예외 문구에는 쿠키 내용이 들어갈 수 있어 넘기지 않음
    private Map<String, Object> _decryptSession(String token) {
        JWEObject jwe;
        try {
            jwe = JWEObject.parse(token);
        } catch (ParseException | RuntimeException e) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
        }
        // 토큰 헤더가 고른 방식을 따르지 않고, 정한 방식일 때만 풂. 압축은 풀기 전에 거절
        JWEHeader header = jwe.getHeader();
        if (!JWEAlgorithm.DIR.equals(header.getAlgorithm()) || !EncryptionMethod.A256GCM.equals(header.getEncryptionMethod())
                || header.getCompressionAlgorithm() != null) {
            throw _authenticationFailed(AuthenticationFailureCode.ALGORITHM_NOT_ALLOWED);
        }
        Map<String, Object> session;
        try {
            jwe.decrypt(webSessionDecrypter);
            session = jwe.getPayload().toJSONObject();
        } catch (JOSEException | RuntimeException e) {
            throw _authenticationFailed(AuthenticationFailureCode.SIGNATURE_INVALID);
        }
        if (session == null) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_MALFORMED);
        }
        return session;
    }

    private void _validSession(Map<String, Object> session) {
        // 정수가 아니거나 long 범위를 넘으면 Long이 아님
        if (!(session.get(Claims.EXPIRATION) instanceof Long expiration) || !(session.get(Claims.ISSUED_AT) instanceof Long issuedAt)) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
        long now = Instant.now().getEpochSecond();
        if (issuedAt > now + SESSION_CLOCK_SKEW_SECONDS) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
        if (Math.min(expiration, issuedAt + SESSION_MAX_AGE_SECONDS) <= now - SESSION_CLOCK_SKEW_SECONDS) {
            throw _authenticationFailed(AuthenticationFailureCode.TOKEN_EXPIRED);
        }
        if (!(session.get(SESSION_USER_ID) instanceof Long userId) || userId <= 0
                || !_isValidSubject(session.get(SESSION_EMPLOYEE_NUMBER))) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
    }

    // 예외의 종류만 봄 (문구는 보지 않음)
    private AuthenticationFailureCode _failureCode(RuntimeException e) {
        if (e instanceof ExpiredJwtException) {
            return AuthenticationFailureCode.TOKEN_EXPIRED;
        }
        if (e instanceof SignatureException) {
            return AuthenticationFailureCode.SIGNATURE_INVALID;
        }
        // 정한 알고리즘이 아니거나(JwtConfig) 서명이 없음
        if (e instanceof UnsupportedJwtException) {
            return AuthenticationFailureCode.ALGORITHM_NOT_ALLOWED;
        }
        // JwtParser가 값을 요구하는 클레임은 iss뿐임
        if (e instanceof InvalidClaimException) {
            return AuthenticationFailureCode.ISSUER_INVALID;
        }
        // 사용 시작 시각(nbf)이 아직 오지 않음
        if (e instanceof PrematureJwtException) {
            return AuthenticationFailureCode.CLAIM_INVALID;
        }
        if (e instanceof JwtException || e instanceof IllegalArgumentException) {
            return AuthenticationFailureCode.TOKEN_MALFORMED;
        }
        return AuthenticationFailureCode.VERIFICATION_ERROR;
    }

    // 응답은 사유와 관계없이 같고, 사유 코드는 접근 로그에만 남음
    private DomainException _authenticationFailed(AuthenticationFailureCode failureCode) {
        DomainException exception = new DomainException(ErrorInfo.ERROR_1001);
        exception.initCause(new FailureReasonException(failureCode.name()));
        return exception;
    }

    private void _validCommonClaims(Claims claims) {
        // exp 필수: jjwt 0.11.5는 exp가 없으면 만료 검사를 건너뛰고 통과시킴
        if (claims.get(Claims.EXPIRATION) == null) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
        // iss는 auth 발급 토큰에만 있음 → common 토큰으로 받지 않음
        if (claims.containsKey(Claims.ISSUER)) {
            throw _authenticationFailed(AuthenticationFailureCode.ISSUER_INVALID);
        }
        _validEmployeeClaims(claims);
    }

    // iss = 게이트웨이는 gatewayJwtParser(requireIssuer)가 이미 봄
    private void _validGatewayClaims(Claims claims) {
        // exp 필수: jjwt 0.11.5는 exp가 없으면 만료 검사를 건너뛰고 통과시킴
        if (claims.get(Claims.EXPIRATION) == null) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
        _validEmployeeClaims(claims);
    }

    // sub = 로그인 아이디, userId = 사용자 ID (common·게이트웨이 공통)
    private void _validEmployeeClaims(Claims claims) {
        if (!_isValidSubject(claims.get(Claims.SUBJECT))) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
        if (_parseUserId(claims.get(CLAIM_USER_ID)) == null) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
    }

    // iss = 기대 발급자는 authJwtParser(requireIssuer)가 이미 봄
    private void _validAuthClaims(Claims claims) {
        // exp 필수: jjwt 0.11.5는 exp가 없으면 만료 검사를 건너뛰고 통과시킴
        if (claims.get(Claims.EXPIRATION) == null) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
        // sub = 사용자 ID (common userId와 같은 규칙)
        if (_parseUserId(claims.get(Claims.SUBJECT)) == null) {
            throw _authenticationFailed(AuthenticationFailureCode.CLAIM_INVALID);
        }
    }

    // sub = 로그인 아이디 → 하위 헤더 값으로 쓰므로 문자열이고 비어 있지 않으며 제어 문자(CR·LF 등)가 없어야 함
    private boolean _isValidSubject(Object subject) {
        if (!(subject instanceof String value) || value.isBlank()) {
            return false;
        }
        return value.chars().noneMatch(Character::isISOControl);
    }

    // 사용자 ID = 숫자만 든 문자열, long 범위, 0보다 큼. 아니면 null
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

    private AuthenticationVerifyDomainServiceOutput _setCommonVerifyDomainServiceOutput(Claims claims) {
        AuthenticationVerifyDomainServiceOutput output = new AuthenticationVerifyDomainServiceOutput();
        output.setUserId(_parseUserId(claims.get(CLAIM_USER_ID)));
        output.setEmployeeNumber((String) claims.get(Claims.SUBJECT));
        return output;
    }

    private AuthenticationVerifyDomainServiceOutput _setSessionVerifyDomainServiceOutput(Map<String, Object> session) {
        AuthenticationVerifyDomainServiceOutput output = new AuthenticationVerifyDomainServiceOutput();
        output.setUserId((Long) session.get(SESSION_USER_ID));
        output.setEmployeeNumber((String) session.get(SESSION_EMPLOYEE_NUMBER));
        return output;
    }

    // auth 토큰에는 로그인 아이디가 없음 → employeeNumber는 채우지 않음 (대체값 금지)
    private AuthenticationVerifyDomainServiceOutput _setAuthVerifyDomainServiceOutput(Claims claims) {
        AuthenticationVerifyDomainServiceOutput output = new AuthenticationVerifyDomainServiceOutput();
        output.setUserId(_parseUserId(claims.get(Claims.SUBJECT)));
        return output;
    }
}
