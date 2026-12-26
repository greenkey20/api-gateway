package com.tradegene.api_gateway.support;

import io.jsonwebtoken.CompressionCodecs;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 테스트용 JWT 생성기 (common·auth·게이트웨이). 모든 토큰은 테스트 안에서 정한 가짜 키로 서명함 (실제 서명 키 사용 금지, CLAUDE.md 8절).
 * TEST_SECRET·AUTH_TEST_SECRET·AUTH_ISSUER·GATEWAY_TEST_SECRET은 src/test/resources/config/application.properties의
 * jwt.common.secret·jwt.auth.secret·jwt.auth.issuer·jwt.gateway.secret과 같은 값이어야 함.
 * common 토큰 모양 = common 발급과 같음 (UserDomainService 750~753·JwtProvider: sub = 로그인 아이디, userId·roles = 문자열, iat·exp, kid 헤더, HS512).
 * auth 토큰 모양 = auth 발급과 같음 (auth JwtProvider.generateToken: sub = 사용자 ID 문자열, iat·exp·iss, kid 헤더, HS256).
 * 게이트웨이 토큰 모양 = GatewayTokenDomainService 발급과 같음 (sub = 로그인 아이디, userId 문자열, iss·jti·iat·exp, HS384).
 */
public final class TestJwtTokens {

    public static final String TEST_SECRET = "test-only-fake-common-jwt-signing-key-not-used-by-any-server-0123456789";

    // 테스트 키와 다른 가짜 키 (서명 불일치 경우)
    public static final String OTHER_SECRET = "another-test-only-fake-key-for-signature-mismatch-cases-abcdefghijklmn";

    public static final String EMPLOYEE_NUMBER = "E12345";

    public static final String USER_ID = "42";

    // auth 가짜 키 (common 가짜 키와 다른 값). HS256 최소는 32바이트지만, 같은 키 바이트로 HS512 서명한 토큰도 만들 수 있게 64바이트 이상으로 둠
    public static final String AUTH_TEST_SECRET = "test-only-fake-auth-jwt-signing-key-not-used-by-any-server-hs-abcdefgh";

    // auth 가짜 기대 발급자 (iss)
    public static final String AUTH_ISSUER = "test-fake-auth-issuer";

    // auth 토큰의 sub (사용자 ID 문자열)
    public static final String AUTH_USER_ID = "77";

    // 게이트웨이 가짜 키 (common·auth 가짜 키와 다른 값). 같은 키 바이트로 HS512 서명한 토큰도 만들 수 있게 64바이트 이상으로 둠
    public static final String GATEWAY_TEST_SECRET = "test-only-fake-gateway-jwt-signing-key-not-used-by-any-server-9876543210";

    // 게이트웨이 토큰 발급자 (iss)
    public static final String GATEWAY_ISSUER = "api-gateway";

    private TestJwtTokens() {
    }

    /** common 발급과 같은 모양의 클레임 (sub 제외). */
    public static Map<String, Object> commonClaims() {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("roles", "1");
        claims.put("userId", USER_ID);
        return claims;
    }

    /** 유효한 common 토큰 (HS512, 테스트 키, 1시간 뒤 만료). */
    public static String validToken() {
        return builder(commonClaims(), EMPLOYEE_NUMBER, Instant.now().plus(Duration.ofHours(1)))
                .signWith(hmacKey(TEST_SECRET, SignatureAlgorithm.HS512), SignatureAlgorithm.HS512)
                .compact();
    }

    /** 클레임·sub·exp를 정해 HS512·테스트 키로 서명함. sub·exp가 null이면 넣지 않음. */
    public static String hs512(Map<String, Object> claims, String subject, Instant expiration) {
        return builder(claims, subject, expiration)
                .signWith(hmacKey(TEST_SECRET, SignatureAlgorithm.HS512), SignatureAlgorithm.HS512)
                .compact();
    }

    /** 유효한 모양이지만 다른 키로 서명한 토큰. */
    public static String signedWithOtherKey() {
        return builder(commonClaims(), EMPLOYEE_NUMBER, Instant.now().plus(Duration.ofHours(1)))
                .signWith(hmacKey(OTHER_SECRET, SignatureAlgorithm.HS512), SignatureAlgorithm.HS512)
                .compact();
    }

    /** 같은 테스트 키 바이트로 HS256 서명한 토큰 (헤더 alg를 믿으면 통과하는 경우). */
    public static String hs256WithSameKey() {
        return builder(commonClaims(), EMPLOYEE_NUMBER, Instant.now().plus(Duration.ofHours(1)))
                .signWith(hmacKey(TEST_SECRET, SignatureAlgorithm.HS256), SignatureAlgorithm.HS256)
                .compact();
    }

    /** 테스트 안에서 만든 RSA 키로 RS256 서명한 토큰. */
    public static String rs256() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            return builder(commonClaims(), EMPLOYEE_NUMBER, Instant.now().plus(Duration.ofHours(1)))
                    .signWith(keyPair.getPrivate(), SignatureAlgorithm.RS256)
                    .compact();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 서명 없는 토큰 (헤더 alg = none, 서명 칸 비움). */
    public static String algNone() {
        String header = "{\"alg\":\"none\",\"kid\":\"my-app-key\"}";
        long exp = Instant.now().plus(Duration.ofHours(1)).getEpochSecond();
        String payload = "{\"roles\":\"1\",\"userId\":\"" + USER_ID + "\",\"sub\":\"" + EMPLOYEE_NUMBER
                + "\",\"exp\":" + exp + "}";
        return base64Url(header) + "." + base64Url(payload) + ".";
    }

    /** 테스트 키·HS512로 서명했지만 본문을 DEFLATE로 압축한 토큰 (헤더 zip = DEF). */
    public static String compressed() {
        return builder(commonClaims(), EMPLOYEE_NUMBER, Instant.now().plus(Duration.ofHours(1)))
                .compressWith(CompressionCodecs.DEFLATE)
                .signWith(hmacKey(TEST_SECRET, SignatureAlgorithm.HS512), SignatureAlgorithm.HS512)
                .compact();
    }

    /** 서명 칸의 첫 글자를 바꾼 토큰. */
    public static String tamperedSignature() {
        String token = validToken();
        int signatureStart = token.lastIndexOf('.') + 1;
        char first = token.charAt(signatureStart);
        char replaced = first == 'A' ? 'B' : 'A';
        return token.substring(0, signatureStart) + replaced + token.substring(signatureStart + 1);
    }

    /** 본문(payload)의 userId만 바꾸고 원래 서명을 그대로 붙인 토큰. */
    public static String tamperedPayload() {
        String token = validToken();
        String[] parts = token.split("\\.");
        long exp = Instant.now().plus(Duration.ofHours(1)).getEpochSecond();
        String payload = "{\"roles\":\"1\",\"userId\":\"999\",\"sub\":\"" + EMPLOYEE_NUMBER + "\",\"exp\":" + exp + "}";
        return parts[0] + "." + base64Url(payload) + "." + parts[2];
    }

    /* ===== auth 토큰 ===== */

    /** auth 발급과 같은 모양의 클레임 (sub 제외): iss = 테스트 기대 발급자. */
    public static Map<String, Object> authClaims() {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", AUTH_ISSUER);
        return claims;
    }

    /** 유효한 auth 토큰 (HS256, auth 테스트 키, sub = AUTH_USER_ID, 1시간 뒤 만료). */
    public static String validAuthToken() {
        return hs256Auth(authClaims(), AUTH_USER_ID, Instant.now().plus(Duration.ofHours(1)));
    }

    /** 클레임·sub·exp를 정해 HS256·auth 테스트 키로 서명함. sub·exp가 null이면 넣지 않음. */
    public static String hs256Auth(Map<String, Object> claims, String subject, Instant expiration) {
        return sign(AUTH_TEST_SECRET, SignatureAlgorithm.HS256, claims, subject, expiration);
    }

    /** 키 문자열(UTF-8 바이트)·HMAC 알고리즘·클레임·sub·exp를 모두 정해 서명함. sub·exp가 null이면 넣지 않음. */
    public static String sign(String secret, SignatureAlgorithm algorithm, Map<String, Object> claims, String subject,
            Instant expiration) {
        return builder(claims, subject, expiration)
                .signWith(hmacKey(secret, algorithm), algorithm)
                .compact();
    }

    /** auth 모양 토큰을 테스트 안에서 만든 RSA 키로 RS256 서명함. */
    public static String authRs256() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            return builder(authClaims(), AUTH_USER_ID, Instant.now().plus(Duration.ofHours(1)))
                    .signWith(keyPair.getPrivate(), SignatureAlgorithm.RS256)
                    .compact();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 서명 없는 auth 모양 토큰 (헤더 alg = none, 서명 칸 비움). */
    public static String authAlgNone() {
        long exp = Instant.now().plus(Duration.ofHours(1)).getEpochSecond();
        String payload = "{\"sub\":\"" + AUTH_USER_ID + "\",\"iss\":\"" + AUTH_ISSUER + "\",\"exp\":" + exp + "}";
        return base64Url("{\"alg\":\"none\",\"kid\":\"my-app-key\"}") + "." + base64Url(payload) + ".";
    }

    /** auth 테스트 키·HS256으로 서명했지만 본문을 DEFLATE로 압축한 토큰 (헤더 zip = DEF). */
    public static String authCompressed() {
        return builder(authClaims(), AUTH_USER_ID, Instant.now().plus(Duration.ofHours(1)))
                .compressWith(CompressionCodecs.DEFLATE)
                .signWith(hmacKey(AUTH_TEST_SECRET, SignatureAlgorithm.HS256), SignatureAlgorithm.HS256)
                .compact();
    }

    /** 유효한 auth 토큰의 본문(payload) sub만 바꾸고 원래 서명을 그대로 붙인 토큰. */
    public static String authTamperedPayload() {
        String[] parts = validAuthToken().split("\\.");
        long exp = Instant.now().plus(Duration.ofHours(1)).getEpochSecond();
        String payload = "{\"sub\":\"999\",\"iss\":\"" + AUTH_ISSUER + "\",\"exp\":" + exp + "}";
        return parts[0] + "." + base64Url(payload) + "." + parts[2];
    }

    /* ===== 게이트웨이 토큰 ===== */

    /** 게이트웨이 발급과 같은 모양의 클레임 (sub 제외). */
    public static Map<String, Object> gatewayClaims() {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", GATEWAY_ISSUER);
        claims.put("userId", USER_ID);
        claims.put("jti", "test-jti");
        return claims;
    }

    /** 유효한 게이트웨이 토큰 (HS384, 게이트웨이 테스트 키, 1시간 뒤 만료). */
    public static String validGatewayToken() {
        return hs384Gateway(gatewayClaims(), EMPLOYEE_NUMBER, Instant.now().plus(Duration.ofHours(1)));
    }

    /** 클레임·sub·exp를 정해 HS384·게이트웨이 테스트 키로 서명함. sub·exp가 null이면 넣지 않음. */
    public static String hs384Gateway(Map<String, Object> claims, String subject, Instant expiration) {
        return sign(GATEWAY_TEST_SECRET, SignatureAlgorithm.HS384, claims, subject, expiration);
    }

    /** 게이트웨이 테스트 키·HS384로 서명했지만 본문을 DEFLATE로 압축한 토큰 (헤더 zip = DEF). */
    public static String gatewayCompressed() {
        return builder(gatewayClaims(), EMPLOYEE_NUMBER, Instant.now().plus(Duration.ofHours(1)))
                .compressWith(CompressionCodecs.DEFLATE)
                .signWith(hmacKey(GATEWAY_TEST_SECRET, SignatureAlgorithm.HS384), SignatureAlgorithm.HS384)
                .compact();
    }

    /** 유효한 게이트웨이 토큰의 본문(payload) userId만 바꾸고 원래 서명을 그대로 붙인 토큰. */
    public static String gatewayTamperedPayload() {
        String[] parts = validGatewayToken().split("\\.");
        long exp = Instant.now().plus(Duration.ofHours(1)).getEpochSecond();
        String payload = "{\"iss\":\"" + GATEWAY_ISSUER + "\",\"userId\":\"999\",\"sub\":\"" + EMPLOYEE_NUMBER
                + "\",\"exp\":" + exp + "}";
        return parts[0] + "." + base64Url(payload) + "." + parts[2];
    }

    /** 토큰의 헤더 칸(첫 세그먼트)을 주어진 문자열로 바꿈 (Base64URL 인코딩 없이 그대로 넣음). 서명은 그대로라 검증은 실패함. */
    public static String replaceHeaderSegment(String token, String rawHeaderSegment) {
        return rawHeaderSegment + token.substring(token.indexOf('.'));
    }

    /** JSON 문자열을 Base64URL(패딩 없음)로 인코딩함. */
    public static String base64UrlJson(String json) {
        return base64Url(json);
    }

    private static JwtBuilder builder(Map<String, Object> claims, String subject, Instant expiration) {
        JwtBuilder builder = Jwts.builder()
                .setHeaderParam("kid", "my-app-key")
                .setClaims(new LinkedHashMap<>(claims))
                .setIssuedAt(new Date());
        if (subject != null) {
            builder.setSubject(subject);
        }
        if (expiration != null) {
            builder.setExpiration(Date.from(expiration));
        }
        return builder;
    }

    private static SecretKeySpec hmacKey(String secret, SignatureAlgorithm algorithm) {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), algorithm.getJcaName());
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
