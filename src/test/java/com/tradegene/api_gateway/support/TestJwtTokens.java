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
 * 테스트용 common JWT 생성기. 모든 토큰은 테스트 안에서 정한 가짜 키로 서명함 (실제 서명 키 사용 금지, CLAUDE.md 8절).
 * TEST_SECRET은 src/test/resources/config/application.properties의 jwt.common.secret과 같은 값이어야 함.
 * 기본 토큰 모양 = common 발급과 같음 (UserDomainService 750~753·JwtProvider: sub = 사번, userId·roles = 문자열, iat·exp, kid 헤더, HS512).
 */
public final class TestJwtTokens {

    public static final String TEST_SECRET = "test-only-fake-common-jwt-signing-key-not-used-by-any-server-0123456789";

    // 테스트 키와 다른 가짜 키 (서명 불일치 경우)
    public static final String OTHER_SECRET = "another-test-only-fake-key-for-signature-mismatch-cases-abcdefghijklmn";

    public static final String EMPLOYEE_NUMBER = "E12345";

    public static final String USER_ID = "42";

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
