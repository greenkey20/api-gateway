package com.tradegene.api_gateway.commandservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

import com.nimbusds.jose.JWEDecrypter;
import com.nimbusds.jose.JWEObject;
import com.tradegene.api_gateway.support.TestJwtTokens;
import com.tradegene.api_gateway.support.TestSessionCookies;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.CompressionException;
import io.jsonwebtoken.IncorrectClaimException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MissingClaimException;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;

/**
 * JWT 검증기 설정 테스트: common 키가 없거나 비었거나 64바이트(HS512 최소) 미만, auth 키가 없거나 비었거나 32바이트(HS256 최소) 미만,
 * auth 기대 발급자가 없거나 비면 컨텍스트가 뜨지 않고, 실패 문구에 설정 키 이름만 있고 값은 없는지 확인함.
 * 키 길이는 문자 수가 아니라 UTF-8 바이트 수로 봄. 한 발급처 설정을 볼 때 다른 발급처 설정은 유효한 테스트 값으로 둠.
 * 라이브러리 기본 동작 관찰도 함께 둠: exp 없는 토큰 통과(→ exp 필수는 AuthenticationDomainService),
 * 같은 키 HS256·zip 토큰 통과(→ 이 설정이 알고리즘 고정·zip 거절을 하는 이유).
 */
class JwtConfigTest {

    private static final String PROPERTY = "jwt.common.secret";

    private static final String AUTH_SECRET_PROPERTY = "jwt.auth.secret";

    private static final String AUTH_ISSUER_PROPERTY = "jwt.auth.issuer";

    private static final String GATEWAY_SECRET_PROPERTY = "jwt.gateway.secret";

    private static final String WEB_SESSION_SECRET_PROPERTY = "jwt.web-session.secret";

    private static final String COMMON_PARSER = "commonJwtParser";

    private static final String AUTH_PARSER = "authJwtParser";

    private static final String GATEWAY_PARSER = "gatewayJwtParser";

    // common 설정을 보는 테스트: auth 설정은 유효한 테스트 값
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(JwtConfig.class)
            .withPropertyValues(AUTH_SECRET_PROPERTY + "=" + TestJwtTokens.AUTH_TEST_SECRET,
                    AUTH_ISSUER_PROPERTY + "=" + TestJwtTokens.AUTH_ISSUER,
                    GATEWAY_SECRET_PROPERTY + "=" + TestJwtTokens.GATEWAY_TEST_SECRET,
                    WEB_SESSION_SECRET_PROPERTY + "=" + TestSessionCookies.TEST_SECRET);

    // auth 설정을 보는 테스트: common 설정은 유효한 테스트 값
    private final ApplicationContextRunner authContextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(JwtConfig.class)
            .withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET,
                    GATEWAY_SECRET_PROPERTY + "=" + TestJwtTokens.GATEWAY_TEST_SECRET,
                    WEB_SESSION_SECRET_PROPERTY + "=" + TestSessionCookies.TEST_SECRET);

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
    @DisplayName("64바이트 키는 기동하고 common·auth·게이트웨이 JwtParser 빈이 이름대로 하나씩 만들어짐")
    void 키_64바이트_기동() {
        contextRunner.withPropertyValues(PROPERTY + "=" + "k".repeat(64)).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(JwtParser.class)).containsOnlyKeys(COMMON_PARSER, AUTH_PARSER, GATEWAY_PARSER);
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
            JwtParser parser = context.getBean(COMMON_PARSER, JwtParser.class);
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
            JwtParser parser = context.getBean(COMMON_PARSER, JwtParser.class);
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
                assertThatThrownBy(() -> context.getBean(COMMON_PARSER, JwtParser.class).parseClaimsJws(hs256))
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
                assertThatThrownBy(() -> context.getBean(COMMON_PARSER, JwtParser.class).parseClaimsJws(compressed))
                        .isInstanceOf(CompressionException.class));
    }

    /* ===== 값 안의 자리표시자 (서명 키 4개 공통) ===== */

    @ParameterizedTest(name = "{0}")
    @DisplayName("서명 키 값 안의 ${…}를 풀지 못해 실패해도 예외 문구에 값이 없음")
    @ValueSource(strings = {PROPERTY, AUTH_SECRET_PROPERTY, GATEWAY_SECRET_PROPERTY, WEB_SESSION_SECRET_PROPERTY})
    void 값_안의_자리표시자_실패(String property) {
        // 자리표시자가 없으면 네 설정 모두에서 유효한 값
        String value = "fake-value-" + "v".repeat(64);
        ApplicationContextRunner validRunner = contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET);
        validRunner.withPropertyValues(property + "=" + value).run(context -> assertThat(context).hasNotFailed());

        validRunner.withPropertyValues(property + "=" + value + "${not-defined}").run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure())).doesNotContain(value).contains(property);
        });
    }

    /** 예외와 그 원인, 함께 붙은 예외(suppressed)의 문구 전체. */
    private static String messages(Throwable failure) {
        List<String> messages = new ArrayList<>();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            messages.add(String.valueOf(current.getMessage()));
            for (Throwable suppressed : current.getSuppressed()) {
                messages.add(messages(suppressed));
            }
        }
        return String.join("\n", messages);
    }

    /* ===== auth 발급처 (authJwtParser) ===== */

    @Test
    @DisplayName("jwt.auth.secret 설정이 없으면 기동 실패, 문구에 키 이름이 있음")
    void auth_키_없음_기동_실패() {
        authContextRunner.withPropertyValues(AUTH_ISSUER_PROPERTY + "=" + TestJwtTokens.AUTH_ISSUER).run(context -> {
            assertThat(context).hasFailed();
            Throwable root = rootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class).hasMessageContaining(AUTH_SECRET_PROPERTY);
        });
    }

    @ParameterizedTest(name = "\"{0}\"")
    @DisplayName("jwt.auth.secret 값이 비었거나 공백뿐이면 기동 실패")
    @ValueSource(strings = {"", "   "})
    void auth_키_빈_값_기동_실패(String value) {
        authContextRunner.withPropertyValues(AUTH_SECRET_PROPERTY + "=" + value,
                AUTH_ISSUER_PROPERTY + "=" + TestJwtTokens.AUTH_ISSUER).run(context -> {
            assertThat(context).hasFailed();
            Throwable root = rootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class).hasMessageContaining(AUTH_SECRET_PROPERTY);
        });
    }

    @Test
    @DisplayName("31바이트 auth 키는 기동 실패, 문구에 키 이름만 있고 키 값·실제 길이는 없음")
    void auth_키_31바이트_기동_실패() {
        String secret = "a".repeat(30) + "Q";
        authContextRunner.withPropertyValues(AUTH_SECRET_PROPERTY + "=" + secret,
                AUTH_ISSUER_PROPERTY + "=" + TestJwtTokens.AUTH_ISSUER).run(context -> {
            assertThat(context).hasFailed();
            Throwable root = rootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(AUTH_SECRET_PROPERTY)
                    .hasMessageNotContaining(secret)
                    .hasMessageNotContaining("31");
        });
    }

    @Test
    @DisplayName("32바이트 auth 키는 기동함")
    void auth_키_32바이트_기동() {
        authContextRunner.withPropertyValues(AUTH_SECRET_PROPERTY + "=" + "a".repeat(32),
                AUTH_ISSUER_PROPERTY + "=" + TestJwtTokens.AUTH_ISSUER).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(JwtParser.class)).containsOnlyKeys(COMMON_PARSER, AUTH_PARSER, GATEWAY_PARSER);
        });
    }

    @Test
    @DisplayName("jwt.auth.issuer 설정이 없으면 기동 실패, 문구에 키 이름이 있음")
    void auth_발급자_없음_기동_실패() {
        authContextRunner.withPropertyValues(AUTH_SECRET_PROPERTY + "=" + TestJwtTokens.AUTH_TEST_SECRET).run(context -> {
            assertThat(context).hasFailed();
            assertThat(rootCause(context.getStartupFailure())).hasMessageContaining(AUTH_ISSUER_PROPERTY);
        });
    }

    @ParameterizedTest(name = "\"{0}\"")
    @DisplayName("jwt.auth.issuer 값이 비었거나 공백뿐이면 기동 실패")
    @ValueSource(strings = {"", "   "})
    void auth_발급자_빈_값_기동_실패(String value) {
        authContextRunner.withPropertyValues(AUTH_SECRET_PROPERTY + "=" + TestJwtTokens.AUTH_TEST_SECRET,
                AUTH_ISSUER_PROPERTY + "=" + value).run(context -> {
            assertThat(context).hasFailed();
            Throwable root = rootCause(context.getStartupFailure());
            assertThat(root).isInstanceOf(IllegalStateException.class).hasMessageContaining(AUTH_ISSUER_PROPERTY);
        });
    }

    @Test
    @DisplayName("유효한 auth 토큰(HS256·기대 발급자)은 authJwtParser로 검증되고, 같은 키 바이트로 HS512 서명한 auth 모양 토큰은 거절됨")
    void auth_파서_HS256만_통과() {
        // auth 테스트 키는 64바이트 이상이라 같은 키 바이트로 HS512 서명도 할 수 있음
        String key = TestJwtTokens.AUTH_TEST_SECRET;
        authContextRunner.withPropertyValues(AUTH_SECRET_PROPERTY + "=" + key,
                AUTH_ISSUER_PROPERTY + "=" + TestJwtTokens.AUTH_ISSUER).run(context -> {
            JwtParser parser = context.getBean(AUTH_PARSER, JwtParser.class);
            Instant future = Instant.now().plus(Duration.ofMinutes(5));
            String hs256 = TestJwtTokens.sign(key, SignatureAlgorithm.HS256, TestJwtTokens.authClaims(),
                    TestJwtTokens.AUTH_USER_ID, future);
            String hs512 = TestJwtTokens.sign(key, SignatureAlgorithm.HS512, TestJwtTokens.authClaims(),
                    TestJwtTokens.AUTH_USER_ID, future);

            assertThat(parser.parseClaimsJws(hs256).getBody().getSubject()).isEqualTo(TestJwtTokens.AUTH_USER_ID);
            assertThatThrownBy(() -> parser.parseClaimsJws(hs512)).isInstanceOf(UnsupportedJwtException.class);
        });
    }

    @Test
    @DisplayName("authJwtParser는 iss가 없거나 기대 발급자와 다르면 거절함")
    void auth_파서_iss_규칙() {
        authContextRunner.withPropertyValues(AUTH_SECRET_PROPERTY + "=" + TestJwtTokens.AUTH_TEST_SECRET,
                AUTH_ISSUER_PROPERTY + "=" + TestJwtTokens.AUTH_ISSUER).run(context -> {
            JwtParser parser = context.getBean(AUTH_PARSER, JwtParser.class);
            Instant future = Instant.now().plus(Duration.ofMinutes(5));
            Map<String, Object> otherIssuer = TestJwtTokens.authClaims();
            otherIssuer.put("iss", "other-issuer");

            assertThatThrownBy(() -> parser.parseClaimsJws(
                    TestJwtTokens.hs256Auth(new LinkedHashMap<>(), TestJwtTokens.AUTH_USER_ID, future)))
                    .isInstanceOf(MissingClaimException.class);
            assertThatThrownBy(() -> parser.parseClaimsJws(
                    TestJwtTokens.hs256Auth(otherIssuer, TestJwtTokens.AUTH_USER_ID, future)))
                    .isInstanceOf(IncorrectClaimException.class);
        });
    }

    /* ===== 게이트웨이 (gatewayJwtKey·gatewayJwtParser) ===== */

    @ParameterizedTest(name = "길이 {0}")
    @DisplayName("jwt.gateway.secret이 비었거나 48바이트(HS384 최소) 미만이면 기동 실패, 문구에 키 이름만 있고 값은 없음")
    @ValueSource(ints = {0, 1, 47})
    void 게이트웨이_키_부족_기동_실패(int length) {
        String secret = "g".repeat(length);
        contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET, GATEWAY_SECRET_PROPERTY + "=" + secret)
                .run(context -> {
                    assertThat(context).hasFailed();
                    Throwable root = rootCause(context.getStartupFailure());
                    assertThat(root).isInstanceOf(IllegalStateException.class).hasMessageContaining(GATEWAY_SECRET_PROPERTY);
                    if (length > 1) {
                        assertThat(root).hasMessageNotContaining(secret);
                    }
                });
    }

    @Test
    @DisplayName("48바이트 게이트웨이 키는 기동함")
    void 게이트웨이_키_48바이트_기동() {
        contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET,
                GATEWAY_SECRET_PROPERTY + "=" + "g".repeat(48)).run(context -> assertThat(context).hasNotFailed());
    }

    private static Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    @ParameterizedTest
    @DisplayName("웹 세션 키가 비면 기동 실패, 문구에 설정 이름이 있음")
    @ValueSource(strings = {"", "   "})
    void 세션_키_비면_기동_실패(String secret) {
        contextRunner.withPropertyValues(PROPERTY + "=" + TestJwtTokens.TEST_SECRET, WEB_SESSION_SECRET_PROPERTY + "=" + secret)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(rootCause(context.getStartupFailure())).isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining(WEB_SESSION_SECRET_PROPERTY);
                });
    }

    @Test
    @DisplayName("웹 세션 키 줄이 없어도 기동 실패")
    void 세션_키_없으면_기동_실패() {
        assertThatThrownBy(() -> new JwtConfig().webSessionDecrypter(new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(WEB_SESSION_SECRET_PROPERTY);
    }

    @Test
    @DisplayName("NextAuth 4.24.14의 로그인 과정이 만든 쿠키(http·https 이름, 1조각·2조각)를 풀어 user_id와 username을 읽음")
    void NextAuth_쿠키_해독() throws Exception {
        JWEDecrypter decrypter = new JwtConfig().webSessionDecrypter(
                new MockEnvironment().withProperty(WEB_SESSION_SECRET_PROPERTY, TestSessionCookies.TEST_SECRET));
        List<String> cookies;
        try (InputStream in = getClass().getResourceAsStream("/nextauth/session-cookies.txt")) {
            cookies = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }

        assertThat(cookies).hasSize(4);
        for (String cookie : cookies) {
            String token = Arrays.stream(cookie.split("; ")).map(part -> part.substring(part.indexOf('=') + 1))
                    .collect(Collectors.joining());
            JWEObject jwe = JWEObject.parse(token);
            jwe.decrypt(decrypter);
            assertThat(jwe.getPayload().toJSONObject()).containsEntry("user_id", TestSessionCookies.USER_ID)
                    .containsEntry("username", TestSessionCookies.EMPLOYEE_NUMBER).containsKeys("iat", "exp");
        }
    }
}
