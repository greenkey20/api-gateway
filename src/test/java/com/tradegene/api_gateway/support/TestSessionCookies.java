package com.tradegene.api_gateway.support;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.CompressionAlgorithm;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectEncrypter;

/**
 * 테스트용 웹 세션 쿠키 생성기. NextAuth 4.24.14의 encode와 같은 모양(JWE, dir·A256GCM)을 가짜 키로 만듦 (실제 키 사용 금지, CLAUDE.md 8절).
 * TEST_SECRET은 src/test/resources/config/application.properties의 jwt.web-session.secret과 같은 값이어야 함.
 * 키 만들기(HKDF)는 운영 코드와 다른 방법(HMAC을 직접 이어 붙임)으로 계산함 → 운영 코드의 실수가 테스트에도 똑같이 들어가지 않게 함.
 * NextAuth가 실제로 만든 쿠키는 src/test/resources/nextauth/session-cookies.txt에 있음.
 */
public final class TestSessionCookies {

    public static final String TEST_SECRET = "test-only-secret-for-p3-7";

    public static final String OTHER_SECRET = "another-test-only-secret";

    public static final String NAME = "next-auth.session-token";

    public static final String SECURE_NAME = "__Secure-next-auth.session-token";

    public static final long USER_ID = 101L;

    public static final String EMPLOYEE_NUMBER = "T0001";

    private static final long SESSION_SECONDS = 36_000;

    private TestSessionCookies() {
    }

    /** 방금 로그인한 쿠키와 같은 모양의 내용: exp는 30일 뒤, iat는 지금. */
    public static Map<String, Object> claims() {
        long now = Instant.now().getEpochSecond();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("user_id", USER_ID);
        claims.put("username", EMPLOYEE_NUMBER);
        claims.put("iat", now);
        claims.put("exp", now + 30L * 24 * 3600);
        claims.put("jti", "11111111-2222-3333-4444-555555555555");
        return claims;
    }

    /** 내용 한 칸을 바꿈. value가 null이면 칸을 뺌. */
    public static Map<String, Object> claimsWith(String name, Object value) {
        Map<String, Object> claims = claims();
        if (value == null) {
            claims.remove(name);
        } else {
            claims.put(name, value);
        }
        return claims;
    }

    /** 발급한 지 secondsAgo초 지난 쿠키의 내용 (exp는 아직 남아 있음). */
    public static Map<String, Object> issued(long secondsAgo) {
        return claimsWith("iat", Instant.now().getEpochSecond() - secondsAgo);
    }

    public static long sessionSeconds() {
        return SESSION_SECONDS;
    }

    public static String validToken() {
        return encrypt(claims());
    }

    public static String encrypt(Map<String, Object> claims) {
        return encrypt(TEST_SECRET, new JWEHeader(JWEAlgorithm.DIR, EncryptionMethod.A256GCM), claims);
    }

    public static String encryptWithOtherKey() {
        return encrypt(OTHER_SECRET, new JWEHeader(JWEAlgorithm.DIR, EncryptionMethod.A256GCM), claims());
    }

    /** 키 길이는 같지만 정하지 않은 암호 방식. */
    public static String encryptWithOtherMethod() {
        return encrypt(TEST_SECRET, new JWEHeader(JWEAlgorithm.DIR, EncryptionMethod.A128CBC_HS256), claims());
    }

    public static String compressed() {
        return encrypt(TEST_SECRET, new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
                .compressionAlgorithm(CompressionAlgorithm.DEF).build(), claims());
    }

    /** 세그먼트(0 헤더 · 2 IV · 3 암호문 · 4 인증 태그) 한 글자를 바꿈. */
    public static String tampered(int segment) {
        String[] parts = validToken().split("\\.", -1);
        char first = parts[segment].charAt(2);
        parts[segment] = parts[segment].substring(0, 2) + (first == 'A' ? 'B' : 'A') + parts[segment].substring(3);
        return String.join(".", parts);
    }

    /** 온전한 쿠키 1개의 Cookie 헤더 값. */
    public static String cookie(String token) {
        return NAME + "=" + token;
    }

    /** NextAuth처럼 .0, .1 …로 나눈 Cookie 헤더 값. */
    public static String chunked(String name, String token, int count) {
        return String.join("; ", chunks(name, token, count));
    }

    public static String[] chunks(String name, String token, int count) {
        int size = (token.length() + count - 1) / count;
        String[] chunks = new String[count];
        for (int i = 0; i < count; i++) {
            chunks[i] = name + "." + i + "=" + token.substring(i * size, Math.min(token.length(), (i + 1) * size));
        }
        return chunks;
    }

    private static String encrypt(String secret, JWEHeader header, Map<String, Object> claims) {
        try {
            JWEObject jwe = new JWEObject(header, new Payload(claims));
            jwe.encrypt(new DirectEncrypter(deriveKey(secret)));
            return jwe.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** RFC 5869: PRK = HMAC(salt(0으로 채운 32바이트), 비밀 값), OKM = HMAC(PRK, info || 0x01) */
    private static byte[] deriveKey(String secret) {
        byte[] prk = hmac(new byte[32], secret.getBytes(StandardCharsets.UTF_8));
        byte[] info = "NextAuth.js Generated Encryption Key".getBytes(StandardCharsets.UTF_8);
        byte[] block = Arrays.copyOf(info, info.length + 1);
        block[info.length] = 1;
        return hmac(prk, block);
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
