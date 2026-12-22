package com.tradegene.api_gateway.commandservice.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.env.MockEnvironment;

import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.infrastructure.config.JwtConfig;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * common JWT 검증 규칙 단위 테스트 (스프링 컨텍스트 없음). 검증기는 실제 설정(JwtConfig)으로 만들고 키만 테스트 키를 씀.
 * 실패는 사유와 관계없이 DomainException(ERROR_1001)이고 예외 문구는 오류 문구 그대로(라이브러리 문구·토큰 없음)인지 봄.
 */
class AuthenticationDomainServiceTest {

    private final AuthenticationDomainService domainService = new AuthenticationDomainService(
            new JwtConfig().commonJwtParser(new MockEnvironment().withProperty("jwt.common.secret", TestJwtTokens.TEST_SECRET)));

    private static AuthenticationVerifyDomainServiceInput input(String token) {
        AuthenticationVerifyDomainServiceInput input = new AuthenticationVerifyDomainServiceInput();
        input.setToken(token);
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
    @DisplayName("유효한 common 토큰은 userId(long)·사번(sub)을 돌려줌")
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

    @Test
    @DisplayName("입력 DTO의 toString에 토큰이 나오지 않음")
    void 입력_toString에_토큰_없음() {
        String token = TestJwtTokens.validToken();

        assertThat(input(token).toString()).doesNotContain(token);
    }

    static Stream<Arguments> rejected() {
        String employee = TestJwtTokens.EMPLOYEE_NUMBER;
        return Stream.of(
                Arguments.of("토큰 null", null),
                Arguments.of("토큰 빈 문자열", ""),
                Arguments.of("토큰 공백", "   "),
                Arguments.of("형식 아님", "abc.def"),
                Arguments.of("만료", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), employee, Instant.now().minusSeconds(1))),
                Arguments.of("다른 키", TestJwtTokens.signedWithOtherKey()),
                Arguments.of("서명 변조", TestJwtTokens.tamperedSignature()),
                Arguments.of("본문 변조", TestJwtTokens.tamperedPayload()),
                Arguments.of("alg none", TestJwtTokens.algNone()),
                Arguments.of("HS256 같은 키", TestJwtTokens.hs256WithSameKey()),
                Arguments.of("RS256", TestJwtTokens.rs256()),
                Arguments.of("zip 헤더", TestJwtTokens.compressed()),
                Arguments.of("exp 없음", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), employee, null)),
                Arguments.of("iss 있음", TestJwtTokens.hs512(claimsWith("iss", "auth"), employee, future())),
                Arguments.of("sub 없음", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), null, future())),
                Arguments.of("sub 공백", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "  ", future())),
                Arguments.of("sub 줄바꿈", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "E1\nX", future())),
                Arguments.of("sub 탭", TestJwtTokens.hs512(TestJwtTokens.commonClaims(), "E1\tX", future())),
                Arguments.of("userId 없음", TestJwtTokens.hs512(claimsWith("userId", null), employee, future())),
                Arguments.of("userId abc", TestJwtTokens.hs512(claimsWith("userId", "abc"), employee, future())),
                Arguments.of("userId 0", TestJwtTokens.hs512(claimsWith("userId", "0"), employee, future())),
                Arguments.of("userId 000", TestJwtTokens.hs512(claimsWith("userId", "000"), employee, future())),
                Arguments.of("userId -1", TestJwtTokens.hs512(claimsWith("userId", "-1"), employee, future())),
                Arguments.of("userId +1", TestJwtTokens.hs512(claimsWith("userId", "+1"), employee, future())),
                Arguments.of("userId 공백 포함", TestJwtTokens.hs512(claimsWith("userId", " 1"), employee, future())),
                Arguments.of("userId 전각 숫자", TestJwtTokens.hs512(claimsWith("userId", "１"), employee, future())),
                Arguments.of("userId long 초과", TestJwtTokens.hs512(claimsWith("userId", "9223372036854775808"), employee, future())),
                Arguments.of("userId JSON 숫자", TestJwtTokens.hs512(claimsWith("userId", 42), employee, future())),
                Arguments.of("exp 문자열", TestJwtTokens.hs512(claimsWith("exp", "abc"), employee, null)),
                Arguments.of("exp 불리언", TestJwtTokens.hs512(claimsWith("exp", true), employee, null)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("규칙에 어긋난 토큰은 DomainException(1001), 예외 문구 = 오류 문구 그대로")
    @MethodSource("rejected")
    void 거절(String caseName, String token) {
        assertThatThrownBy(() -> domainService.verify(input(token)))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1001))
                .hasMessage(ErrorInfo.ERROR_1001.getMessage())
                .hasNoCause();
    }
}
