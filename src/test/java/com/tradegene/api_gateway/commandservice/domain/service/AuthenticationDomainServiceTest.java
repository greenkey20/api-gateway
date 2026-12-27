package com.tradegene.api_gateway.commandservice.domain.service;

import static com.tradegene.api_gateway.commandservice.domain.code.Code.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.infrastructure.config.JwtConfig;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.exception.FailureReasonException;
import com.tradegene.api_gateway.support.TestJwtTokens;
import com.tradegene.api_gateway.support.TestSessionCookies;

import io.jsonwebtoken.SignatureAlgorithm;

/**
 * JWT 검증 규칙 단위 테스트 (스프링 컨텍스트 없음). 검증기는 실제 설정(JwtConfig)으로 만들고 키·발급자만 테스트 값을 씀.
 * 출처별(test_token = common, jwt_token = auth, Bearer = 헤더 alg로 고름) 규칙과 발급처 교차 거절을 봄.
 * 실패는 사유와 관계없이 DomainException(ERROR_1001)이고 예외 문구는 오류 문구 그대로(라이브러리 문구·토큰 없음)인지, 원인에 사유 코드만 있는지 봄.
 */
class AuthenticationDomainServiceTest {

    // common·auth 키가 서로 다른 검증기 (테스트 설정과 같음)
    private final AuthenticationDomainService domainService = domainService(TestJwtTokens.TEST_SECRET, TestJwtTokens.AUTH_TEST_SECRET);

    // common·auth 키 바이트가 같은 검증기 (개발 서버에서 관찰된 경우): 알고리즘 고정·iss 규칙만으로 교차 거절하는지 봄
    private final AuthenticationDomainService sameKeyDomainService = domainService(TestJwtTokens.TEST_SECRET, TestJwtTokens.TEST_SECRET);

    private static AuthenticationDomainService domainService(String commonSecret, String authSecret) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("jwt.common.secret", commonSecret)
                .withProperty("jwt.auth.secret", authSecret)
                .withProperty("jwt.gateway.secret", TestJwtTokens.GATEWAY_TEST_SECRET)
                .withProperty("jwt.web-session.secret", TestSessionCookies.TEST_SECRET);
        JwtConfig config = new JwtConfig();
        ReflectionTestUtils.setField(config, "authIssuer", TestJwtTokens.AUTH_ISSUER);
        return new AuthenticationDomainService(config.commonJwtParser(environment), config.authJwtParser(environment),
                config.gatewayJwtParser(config.gatewayJwtKey(environment)), config.webSessionDecrypter(environment));
    }

    private static AuthenticationVerifyDomainServiceInput input(String token) {
        return input(token, TOKEN_SOURCE_COMMON);
    }

    private static AuthenticationVerifyDomainServiceInput input(String token, String source) {
        AuthenticationVerifyDomainServiceInput input = new AuthenticationVerifyDomainServiceInput();
        input.setToken(token);
        input.setSource(source);
        return input;
    }

    private static Instant future() {
        return Instant.now().plus(Duration.ofHours(1));
    }

    private static Map<String, Object> claimsWith(String name, Object value) {
        Map<String, Object> claims = TestJwtTokens.commonClaims();
        if (value == null) {
            claims.remove(name);
        } else {
            claims.put(name, value);
        }
        return claims;
    }

    @Test
    @DisplayName("유효한 common 토큰은 userId(long)·로그인 아이디(sub)를 돌려줌")
    void 유효한_토큰_통과() {
        AuthenticationVerifyDomainServiceOutput output = domainService.verify(input(TestJwtTokens.validToken()));

        assertThat(output.getUserId()).isEqualTo(Long.parseLong(TestJwtTokens.USER_ID));
        assertThat(output.getEmployeeNumber()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);
    }

    @Test
    @DisplayName("userId가 long 최댓값이면 통과함 (범위 끝)")
    void userId_long_최댓값_통과() {
        String token = TestJwtTokens.hs512(claimsWith("userId", String.valueOf(Long.MAX_VALUE)),
                TestJwtTokens.EMPLOYEE_NUMBER, future());

        assertThat(domainService.verify(input(token)).getUserId()).isEqualTo(Long.MAX_VALUE);
    }

    static Stream<Arguments> issuers() {
        return Stream.of(
                Arguments.of(TOKEN_SOURCE_BEARER, TestJwtTokens.validToken(), TOKEN_SOURCE_COMMON),
                Arguments.of(TOKEN_SOURCE_BEARER, TestJwtTokens.validAuthToken(), TOKEN_SOURCE_AUTH),
                Arguments.of(TOKEN_SOURCE_BEARER, TestJwtTokens.validGatewayToken(), TOKEN_SOURCE_GATEWAY),
                Arguments.of(TOKEN_SOURCE_COMMON, TestJwtTokens.validToken(), TOKEN_SOURCE_COMMON),
                Arguments.of(TOKEN_SOURCE_AUTH, TestJwtTokens.validAuthToken(), TOKEN_SOURCE_AUTH),
                Arguments.of(TOKEN_SOURCE_SESSION, TestSessionCookies.validToken(), TOKEN_SOURCE_SESSION));
    }

    @ParameterizedTest(name = "출처 {0} → {2}")
    @DisplayName("검증 결과에 어느 발급처의 규칙으로 통과했는지가 들어 있음")
    @MethodSource("issuers")
    void 발급처(String source, String token, String issuer) {
        assertThat(domainService.verify(input(token, source)).getIssuer()).isEqualTo(issuer);
    }

    @Test
    @DisplayName("입력 DTO의 toString에 토큰이 나오지 않음")
    void 입력_toString에_토큰_없음() {
        String token = TestJwtTokens.validToken();

        assertThat(input(token).toString()).doesNotContain(token);
    }

    static Stream<Arguments> rejected() {
        String employee = TestJwtTokens.EMPLOYEE_NUMBER;
        return Stream.of(
                Arguments.of("토큰 null", AUTHENTICATION_FAILURE_TOKEN_MISSING, null),
                Arguments.of("토큰 빈 문자열", AUTHENTICATION_FAILURE_TOKEN_MISSING, ""),
                Arguments.of("토큰 공백", AUTHENTICATION_FAILURE_TOKEN_MISSING, "   "),
                Arguments.of("형식 아님", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, "abc.def"),
                Arguments.of("만료", AUTHENTICATION_FAILURE_TOKEN_EXPIRED, TestJwtTokens.hs512(TestJwtTokens.commonClaims(), employee, Instant.now().minusSeconds(1))),
                Arguments.of("다른 키", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.signedWithOtherKey()),
                Arguments.of("서명 변조", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.tamperedSignature()),
                Arguments.of("본문 변조", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.tamperedPayload()),
                Arguments.of("alg none", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.algNone()),
                Arguments.of("HS256 같은 키", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.hs256WithSameKey()),
                Arguments.of("RS256", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.rs256()),
                Arguments.of("zip 헤더", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.compressed()),
                Arguments.of("exp 없음", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(TestJwtTokens.commonClaims(), employee, null)),
                Arguments.of("iss 있음", AUTHENTICATION_FAILURE_ISSUER_INVALID, TestJwtTokens.hs512(claimsWith("iss", "auth"), employee, future())),
                Arguments.of("sub 없음", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(TestJwtTokens.commonClaims(), null, future())),
                Arguments.of("sub 공백", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "  ", future())),
                Arguments.of("sub 줄바꿈", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "E1\nX", future())),
                Arguments.of("sub 탭", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "E1\tX", future())),
                Arguments.of("userId 없음", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", null), employee, future())),
                Arguments.of("userId abc", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", "abc"), employee, future())),
                Arguments.of("userId 0", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", "0"), employee, future())),
                Arguments.of("userId 000", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", "000"), employee, future())),
                Arguments.of("userId -1", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", "-1"), employee, future())),
                Arguments.of("userId +1", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", "+1"), employee, future())),
                Arguments.of("userId 공백 포함", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", " 1"), employee, future())),
                Arguments.of("userId 전각 숫자", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", "１"), employee, future())),
                Arguments.of("userId long 초과", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", "9223372036854775808"), employee, future())),
                Arguments.of("userId JSON 숫자", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(claimsWith("userId", 42), employee, future())),
                Arguments.of("exp 문자열", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.hs512(claimsWith("exp", "abc"), employee, null)),
                Arguments.of("exp 불리언", AUTHENTICATION_FAILURE_VERIFICATION_ERROR, TestJwtTokens.hs512(claimsWith("exp", true), employee, null)),
                Arguments.of("nbf 미래", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs512(
                        claimsWith("nbf", Instant.now().plus(Duration.ofMinutes(30)).getEpochSecond()), employee, future())));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("test_token(common) 규칙에 어긋난 토큰은 DomainException(1001), 예외 문구 = 오류 문구 그대로")
    @MethodSource("rejected")
    void 거절(String caseName, String reason, String token) {
        assertRejected(() -> domainService.verify(input(token)), reason);
    }

    private static void assertRejected(ThrowingCallable call, String reason) {
        assertThat(assertRejected(call).getCause()).hasMessage(reason);
    }

    /** 원인은 사유 코드 하나뿐이고 라이브러리 예외가 이어지지 않음. */
    private static DomainException assertRejected(ThrowingCallable call) {
        DomainException exception = catchThrowableOfType(DomainException.class, call);
        assertThat(exception).hasMessage(ErrorInfo.ERROR_1001.getMessage());
        assertThat(exception.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1001);
        assertThat(exception.getSuppressed()).isEmpty();
        assertThat(exception.getCause()).isInstanceOf(FailureReasonException.class).hasNoCause();
        assertThat(failureCodes()).contains(exception.getCause().getMessage());
        return exception;
    }

    private static List<String> failureCodes() {
        return Stream.of(Code.class.getFields()).map(Field::getName).filter(name -> name.startsWith("AUTHENTICATION_FAILURE_"))
                .map(name -> (String) ReflectionTestUtils.getField(Code.class, name)).toList();
    }

    @Test
    @DisplayName("사유 코드의 글자: 접근 로그를 찾을 때 쓰는 값이라 바꾸지 않음")
    void 사유_코드_값() {
        assertThat(failureCodes()).containsExactlyInAnyOrder("TOKEN_MISSING", "CREDENTIAL_DUPLICATED", "AUTHORIZATION_INVALID",
                "TOKEN_MALFORMED", "ALGORITHM_NOT_ALLOWED", "SIGNATURE_INVALID", "TOKEN_EXPIRED", "ISSUER_INVALID", "CLAIM_INVALID",
                "EMPLOYEE_NUMBER_MISSING", "ORIGIN_MISSING", "VERIFICATION_ERROR");
    }

    /* ===== 출처 ===== */

    @ParameterizedTest(name = "[{0}]")
    @DisplayName("출처가 없거나 정하지 않은 값이면 토큰이 유효해도 DomainException(1001)")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "common", "COMMON ", "OTHER"})
    void 모르는_출처_거절(String source) {
        for (String token : List.of(TestJwtTokens.validToken(), TestJwtTokens.validAuthToken(), TestJwtTokens.validGatewayToken(),
                TestSessionCookies.validToken())) {
            assertRejected(() -> domainService.verify(input(token, source)), AUTHENTICATION_FAILURE_VERIFICATION_ERROR);
        }
    }

    /* ===== auth (jwt_token) ===== */

    private static Map<String, Object> authClaimsWith(String name, Object value) {
        Map<String, Object> claims = TestJwtTokens.authClaims();
        if (value == null) {
            claims.remove(name);
        } else {
            claims.put(name, value);
        }
        return claims;
    }

    @Test
    @DisplayName("유효한 auth 토큰은 userId = sub(long)이고 로그인 아이디는 null (토큰에 로그인 아이디가 없음)")
    void 유효한_auth_토큰_통과() {
        AuthenticationVerifyDomainServiceOutput output = domainService.verify(
                input(TestJwtTokens.validAuthToken(), TOKEN_SOURCE_AUTH));

        assertThat(output.getUserId()).isEqualTo(Long.parseLong(TestJwtTokens.AUTH_USER_ID));
        assertThat(output.getEmployeeNumber()).isNull();
    }

    @Test
    @DisplayName("auth 토큰 sub가 long 최댓값이면 통과함 (범위 끝)")
    void auth_sub_long_최댓값_통과() {
        String token = TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), String.valueOf(Long.MAX_VALUE), future());

        assertThat(domainService.verify(input(token, TOKEN_SOURCE_AUTH)).getUserId()).isEqualTo(Long.MAX_VALUE);
    }

    static Stream<Arguments> authRejected() {
        String userId = TestJwtTokens.AUTH_USER_ID;
        return Stream.of(
                Arguments.of("토큰 빈 문자열", AUTHENTICATION_FAILURE_TOKEN_MISSING, ""),
                Arguments.of("형식 아님", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, "abc.def"),
                Arguments.of("다른 키로 서명", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.sign(TestJwtTokens.OTHER_SECRET, SignatureAlgorithm.HS256,
                        TestJwtTokens.authClaims(), userId, future())),
                Arguments.of("본문 변조", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.authTamperedPayload()),
                Arguments.of("alg none", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.authAlgNone()),
                Arguments.of("RS256", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.authRs256()),
                Arguments.of("같은 키 바이트 HS512", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.sign(TestJwtTokens.AUTH_TEST_SECRET, SignatureAlgorithm.HS512,
                        TestJwtTokens.authClaims(), userId, future())),
                Arguments.of("zip 헤더", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.authCompressed()),
                Arguments.of("exp 없음", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), userId, null)),
                Arguments.of("만료", AUTHENTICATION_FAILURE_TOKEN_EXPIRED, TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), userId, Instant.now().minusSeconds(1))),
                Arguments.of("exp 문자열", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.hs256Auth(authClaimsWith("exp", "abc"), userId, null)),
                Arguments.of("iss 없음", AUTHENTICATION_FAILURE_ISSUER_INVALID, TestJwtTokens.hs256Auth(authClaimsWith("iss", null), userId, future())),
                Arguments.of("iss 다름", AUTHENTICATION_FAILURE_ISSUER_INVALID, TestJwtTokens.hs256Auth(authClaimsWith("iss", "other-issuer"), userId, future())),
                Arguments.of("iss 숫자", AUTHENTICATION_FAILURE_ISSUER_INVALID, TestJwtTokens.hs256Auth(authClaimsWith("iss", 1), userId, future())),
                Arguments.of("sub 없음", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), null, future())),
                Arguments.of("sub 숫자 아님", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), "abc", future())),
                Arguments.of("sub 0", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), "0", future())),
                Arguments.of("sub -1", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), "-1", future())),
                Arguments.of("sub long 초과", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs256Auth(TestJwtTokens.authClaims(), "9223372036854775808", future())),
                Arguments.of("sub JSON 숫자", AUTHENTICATION_FAILURE_CLAIM_INVALID, TestJwtTokens.hs256Auth(authClaimsWith("sub", 77), null, future())),
                Arguments.of("common 토큰(HS512)", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.validToken()));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("jwt_token(auth) 규칙에 어긋난 토큰은 DomainException(1001), 예외 문구 = 오류 문구 그대로")
    @MethodSource("authRejected")
    void auth_거절(String caseName, String reason, String token) {
        assertRejected(() -> domainService.verify(input(token, TOKEN_SOURCE_AUTH)), reason);
    }

    /* ===== 발급처 교차 ===== */

    @Test
    @DisplayName("키가 다를 때: common 토큰은 auth 규칙에서, auth 토큰은 common 규칙에서 거절되고 각자 규칙에서는 통과함")
    void 키가_다를_때_교차_거절() {
        assertRejected(() -> domainService.verify(input(TestJwtTokens.validToken(), TOKEN_SOURCE_AUTH)));
        assertRejected(() -> domainService.verify(input(TestJwtTokens.validAuthToken(), TOKEN_SOURCE_COMMON)));
        assertThat(domainService.verify(input(TestJwtTokens.validToken(), TOKEN_SOURCE_COMMON)).getEmployeeNumber())
                .isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThat(domainService.verify(input(TestJwtTokens.validAuthToken(), TOKEN_SOURCE_AUTH)).getUserId())
                .isEqualTo(Long.parseLong(TestJwtTokens.AUTH_USER_ID));
    }

    @Test
    @DisplayName("키 바이트가 같을 때도 알고리즘 고정·iss 규칙만으로 교차 거절되고 각자 규칙에서는 통과함")
    void 키가_같을_때_교차_거절() {
        String key = TestJwtTokens.TEST_SECRET;
        String commonToken = TestJwtTokens.validToken();
        String authToken = TestJwtTokens.sign(key, SignatureAlgorithm.HS256, TestJwtTokens.authClaims(),
                TestJwtTokens.AUTH_USER_ID, future());
        // 같은 키 바이트로 알고리즘만 바꾼 경우
        String commonShapedHs256 = TestJwtTokens.sign(key, SignatureAlgorithm.HS256, TestJwtTokens.commonClaims(),
                TestJwtTokens.EMPLOYEE_NUMBER, future());
        String authShapedHs512 = TestJwtTokens.sign(key, SignatureAlgorithm.HS512, TestJwtTokens.authClaims(),
                TestJwtTokens.AUTH_USER_ID, future());

        assertRejected(() -> sameKeyDomainService.verify(input(commonToken, TOKEN_SOURCE_AUTH)));
        assertRejected(() -> sameKeyDomainService.verify(input(authToken, TOKEN_SOURCE_COMMON)));
        assertRejected(() -> sameKeyDomainService.verify(input(commonShapedHs256, TOKEN_SOURCE_AUTH)));
        assertRejected(() -> sameKeyDomainService.verify(input(authShapedHs512, TOKEN_SOURCE_COMMON)));
        assertRejected(() -> sameKeyDomainService.verify(input(authShapedHs512, TOKEN_SOURCE_AUTH)));
        // Bearer: 헤더 alg대로 경로를 고른 뒤에도 거절 (HS512 auth 모양 → common 경로에서 iss 있음, HS256 common 모양 → auth 경로에서 iss 없음)
        assertRejected(() -> sameKeyDomainService.verify(input(authShapedHs512, TOKEN_SOURCE_BEARER)));
        assertRejected(() -> sameKeyDomainService.verify(input(commonShapedHs256, TOKEN_SOURCE_BEARER)));
        assertThat(sameKeyDomainService.verify(input(commonToken, TOKEN_SOURCE_COMMON)).getEmployeeNumber())
                .isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThat(sameKeyDomainService.verify(input(authToken, TOKEN_SOURCE_AUTH)).getUserId())
                .isEqualTo(Long.parseLong(TestJwtTokens.AUTH_USER_ID));
    }

    /* ===== Bearer (헤더 alg로 발급처 고르기) ===== */

    @Test
    @DisplayName("Bearer: HS512 common 토큰은 common 규칙으로, HS256 auth 토큰은 auth 규칙으로 통과함")
    void Bearer_헤더_alg로_발급처_고름() {
        AuthenticationVerifyDomainServiceOutput common = domainService.verify(input(TestJwtTokens.validToken(), TOKEN_SOURCE_BEARER));
        AuthenticationVerifyDomainServiceOutput auth = domainService.verify(input(TestJwtTokens.validAuthToken(), TOKEN_SOURCE_BEARER));

        assertThat(common.getUserId()).isEqualTo(Long.parseLong(TestJwtTokens.USER_ID));
        assertThat(common.getEmployeeNumber()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);
        assertThat(auth.getUserId()).isEqualTo(Long.parseLong(TestJwtTokens.AUTH_USER_ID));
        assertThat(auth.getEmployeeNumber()).isNull();
    }

    static Stream<Arguments> bearerRejected() {
        String valid = TestJwtTokens.validToken();
        return Stream.of(
                Arguments.of("alg HS384", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.replaceHeaderSegment(valid,
                        TestJwtTokens.base64UrlJson("{\"alg\":\"HS384\"}"))),
                Arguments.of("alg none", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.algNone()),
                Arguments.of("alg 소문자 hs512", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.replaceHeaderSegment(valid,
                        TestJwtTokens.base64UrlJson("{\"alg\":\"hs512\"}"))),
                Arguments.of("alg 숫자", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.replaceHeaderSegment(valid, TestJwtTokens.base64UrlJson("{\"alg\":512}"))),
                Arguments.of("alg 없음", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.replaceHeaderSegment(valid, TestJwtTokens.base64UrlJson("{}"))),
                Arguments.of("헤더 JSON 배열", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.replaceHeaderSegment(valid, TestJwtTokens.base64UrlJson("[\"HS512\"]"))),
                Arguments.of("헤더 JSON 아님", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.replaceHeaderSegment(valid, TestJwtTokens.base64UrlJson("not-json"))),
                Arguments.of("헤더 Base64URL 아님", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.replaceHeaderSegment(valid, "!!!")),
                Arguments.of("헤더 빈 칸", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, TestJwtTokens.replaceHeaderSegment(valid, "")),
                Arguments.of("점 없음", AUTHENTICATION_FAILURE_TOKEN_MALFORMED, "abcdef"),
                Arguments.of("RS256", AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED, TestJwtTokens.rs256()),
                // 헤더는 HS512라고 하지만 실제로는 HS256 서명 → common 경로로 가서 알고리즘·서명 검증에서 거절
                Arguments.of("헤더 HS512로 바꾼 auth 토큰", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.replaceHeaderSegment(TestJwtTokens.validAuthToken(),
                        TestJwtTokens.base64UrlJson("{\"alg\":\"HS512\",\"kid\":\"my-app-key\"}"))),
                // 헤더는 HS256이라고 하지만 실제로는 HS512 서명한 common 토큰 → auth 경로로 가서 서명·iss 검증에서 거절
                Arguments.of("헤더 HS256으로 바꾼 common 토큰", AUTHENTICATION_FAILURE_SIGNATURE_INVALID, TestJwtTokens.replaceHeaderSegment(valid,
                        TestJwtTokens.base64UrlJson("{\"alg\":\"HS256\",\"kid\":\"my-app-key\"}"))));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("Bearer: 헤더 alg가 HS512·HS256이 아니거나 헤더를 읽을 수 없거나 고른 규칙에서 실패하면 DomainException(1001)")
    @MethodSource("bearerRejected")
    void Bearer_거절(String caseName, String reason, String token) {
        assertRejected(() -> domainService.verify(input(token, TOKEN_SOURCE_BEARER)), reason);
    }

    /* ===== 웹 세션 쿠키 (ADR-035 4-3절) ===== */

    static Stream<Arguments> invalidSessions() {
        long now = Instant.now().getEpochSecond();
        long tenHours = TestSessionCookies.sessionSeconds();
        return Stream.of(
                Arguments.of("다른 키", TestSessionCookies.encryptWithOtherKey(), AUTHENTICATION_FAILURE_SIGNATURE_INVALID),
                Arguments.of("변조", TestSessionCookies.tampered(3), AUTHENTICATION_FAILURE_SIGNATURE_INVALID),
                Arguments.of("정하지 않은 암호 방식", TestSessionCookies.encryptWithOtherMethod(), AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED),
                Arguments.of("압축", TestSessionCookies.compressed(), AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED),
                Arguments.of("서명만 한 JWT", TestJwtTokens.validToken(), AUTHENTICATION_FAILURE_TOKEN_MALFORMED),
                Arguments.of("exp 만료", session("exp", now - 30), AUTHENTICATION_FAILURE_TOKEN_EXPIRED),
                Arguments.of("발급 뒤 10시간 지남, exp는 남음", session("iat", now - tenHours - 30), AUTHENTICATION_FAILURE_TOKEN_EXPIRED),
                Arguments.of("iat가 미래", session("iat", now + 60), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("iat 없음", session("iat", null), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("exp 없음", session("exp", null), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("exp가 문자열", session("exp", String.valueOf(now + 60)), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("exp가 소수", session("exp", now + 60.5), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("user_id 없음", session("user_id", null), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("user_id가 문자열", session("user_id", "101"), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("user_id가 0", session("user_id", 0), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("user_id가 음수", session("user_id", -1), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("user_id가 소수", session("user_id", 101.5), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("user_id가 long 범위를 넘음", session("user_id", 1e20), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("username 없음", session("username", null), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("username 빈 값", session("username", " "), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("username이 숫자", session("username", 5), AUTHENTICATION_FAILURE_CLAIM_INVALID),
                Arguments.of("username에 줄바꿈", session("username", "T0001\r\nuser_id: 1"), AUTHENTICATION_FAILURE_CLAIM_INVALID));
    }

    private static String session(String name, Object value) {
        return TestSessionCookies.encrypt(TestSessionCookies.claimsWith(name, value));
    }

    @ParameterizedTest(name = "{0} → {2}")
    @DisplayName("웹 세션: 규칙과 다르면 1001이고 원인에는 사유 코드만 있음")
    @MethodSource("invalidSessions")
    void 세션_거절(String name, String token, String reason) {
        DomainException thrown = catchThrowableOfType(DomainException.class,
                () -> domainService.verify(input(token, TOKEN_SOURCE_SESSION)));

        assertThat(thrown.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1001);
        assertThat(FailureReasonException.reasonOf(thrown)).isEqualTo(reason);
        assertThat(thrown.getCause().getCause()).isNull();
    }

    @Test
    @DisplayName("웹 세션: user_id는 사용자 ID, username은 로그인 아이디. 만료 뒤 15초 안은 통과")
    void 세션_통과() {
        long now = Instant.now().getEpochSecond();
        for (String token : new String[] {TestSessionCookies.validToken(), session("exp", now - 5),
                session("iat", now - TestSessionCookies.sessionSeconds() - 5), session("iat", now + 5)}) {
            AuthenticationVerifyDomainServiceOutput output = domainService.verify(input(token, TOKEN_SOURCE_SESSION));
            assertThat(output.getUserId()).isEqualTo(TestSessionCookies.USER_ID);
            assertThat(output.getEmployeeNumber()).isEqualTo(TestSessionCookies.EMPLOYEE_NUMBER);
        }
    }

    @Test
    @DisplayName("웹 세션 쿠키 값을 Bearer나 다른 쿠키로 보내면 거절")
    void 세션_다른_출처로는_거절() {
        for (String source : new String[] {TOKEN_SOURCE_BEARER, TOKEN_SOURCE_COMMON, TOKEN_SOURCE_AUTH}) {
            assertThat(catchThrowableOfType(DomainException.class,
                    () -> domainService.verify(input(TestSessionCookies.validToken(), source))).getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1001);
        }
    }
}
