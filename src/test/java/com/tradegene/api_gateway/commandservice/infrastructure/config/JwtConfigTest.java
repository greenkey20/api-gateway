package com.tradegene.api_gateway.commandservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.tradegene.api_gateway.support.TestJwtTokens;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.CompressionException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;

/**
 * JWT 검증기 설정 테스트: 서명 키가 없거나 비었거나 64바이트(HS512 최소) 미만이면 컨텍스트가 뜨지 않고,
 * 실패 문구에 설정 키 이름만 있고 값은 없는지 확인함. 키 길이는 문자 수가 아니라 UTF-8 바이트 수로 봄.
 * 라이브러리 기본 동작 관찰도 함께 둠: exp 없는 토큰 통과(→ exp 필수는 AuthenticationDomainService),
 * 같은 키 HS256·zip 토큰 통과(→ 이 설정이 알고리즘 고정·zip 거절을 하는 이유).
 */
class JwtConfigTest {

    private static final String PROPERTY = "jwt.common.secret";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JwtConfig.class);

    @Test
    @DisplayName("jwt.common.secret 설정이 없으면 기동 실패, 문구에 키 이름이 있음")
    void 키_없음_기동_실패() {
        contextRunner.run(context -> {
            assertThat(context).hasFailed();
            Throwable root = rootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class).hasMessageContaining(PROPERTY);
        });
    }

    @ParameterizedTest(name = "\"{0}\"")
    @DisplayName("jwt.common.secret 값이 비었거나 공백뿐이면 기동 실패")
    @ValueSource(strings = {"", "   "})
    void 키_빈_값_기동_실패(String value) {
        contextRunner.withPropertyValues(PROPERTY + "=" + value).run(context -> {
            assertThat(context).hasFailed();
            Throwable root = rootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class).hasMessageContaining(PROPERTY);
        });
    }

    @Test
    @DisplayName("63바이트 키는 기동 실패, 문구에 키 이름만 있고 키 값은 없음")
    void 키_63바이트_기동_실패() {
        String secret = "k".repeat(62) + "Z";
        contextRunner.withPropertyValues(PROPERTY + "=" + secret).run(context -> {
            assertThat(context).hasFailed();
            Throwable root = rootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(PROPERTY)
                    .hasMessageNotContaining(secret)
                    .hasMessageNotContaining("63");
        });
    }

    @Test
    @DisplayName("64바이트 키는 기동하고 JwtParser 빈이 만들어짐")
    void 키_64바이트_기동() {
        contextRunner.withPropertyValues(PROPERTY + "=" + "k".repeat(64)).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(JwtParser.class);
        });
    }

    @Test
    @DisplayName("한글 22자(UTF-8 66바이트) 키는 문자 수가 아니라 바이트 수로 보아 기동함")
    void 키_길이는_UTF8_바이트() {
        contextRunner.withPropertyValues(PROPERTY + "=" + "가".repeat(22)).run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("관찰: jjwt 0.11.5 파서는 exp 없는 토큰을 통과시킴 (exp 필수는 AuthenticationDomainService가 검사)")
    void 라이브러리는_exp_없는_토큰을_통과시킴() {
        contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET).run(context -> {
            JwtParser parser = context.getBean(JwtParser.class);
            String noExp = TestJwtTokens.hs512(TestJwtTokens.commonClaims(), TestJwtTokens.EMPLOYEE_NUMBER, null);

            Claims claims = parser.parseClaimsJws(noExp).getBody();

            assertThat(claims.getExpiration()).isNull();
            assertThat(claims.getSubject()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);
        });
    }

    @Test
    @DisplayName("유효한 HS512 토큰은 이 설정의 파서로 검증됨")
    void 유효한_토큰_검증() {
        contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET).run(context -> {
            JwtParser parser = context.getBean(JwtParser.class);
            String token = TestJwtTokens.hs512(TestJwtTokens.commonClaims(), TestJwtTokens.EMPLOYEE_NUMBER,
                    Instant.now().plus(Duration.ofMinutes(5)));

            assertThat(parser.parseClaimsJws(token).getBody().get("userId")).isEqualTo(TestJwtTokens.USER_ID);
        });
    }

    @Test
    @DisplayName("관찰: 키만 정한 기본 jjwt 파서는 같은 키 바이트로 HS256 서명한 토큰을 통과시키고, 이 설정의 파서는 거절함")
    void 기본_파서는_HS256을_통과시키고_이_설정은_거절() {
        JwtParser defaultParser = Jwts.parserBuilder()
                .setSigningKey(Keys.hmacShaKeyFor(TestJwtTokens.TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
                .build();
        String hs256 = TestJwtTokens.hs256WithSameKey();

        assertThat(defaultParser.parseClaimsJws(hs256).getBody().getSubject()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);

        contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET).run(context ->
                assertThatThrownBy(() -> context.getBean(JwtParser.class).parseClaimsJws(hs256))
                        .isInstanceOf(UnsupportedJwtException.class));
    }

    @Test
    @DisplayName("관찰: 기본 jjwt 파서는 zip(DEFLATE) 토큰을 풀어서 통과시키고, 이 설정의 파서는 압축 코덱 단계에서 거절함")
    void 기본_파서는_zip을_통과시키고_이_설정은_거절() {
        JwtParser defaultParser = Jwts.parserBuilder()
                .setSigningKey(Keys.hmacShaKeyFor(TestJwtTokens.TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
                .build();
        String compressed = TestJwtTokens.compressed();

        assertThat(defaultParser.parseClaimsJws(compressed).getBody().getSubject()).isEqualTo(TestJwtTokens.EMPLOYEE_NUMBER);

        contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET).run(context ->
                assertThatThrownBy(() -> context.getBean(JwtParser.class).parseClaimsJws(compressed))
                        .isInstanceOf(CompressionException.class));
    }

    private static Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}
