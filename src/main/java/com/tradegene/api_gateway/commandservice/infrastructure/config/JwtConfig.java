package com.tradegene.api_gateway.commandservice.infrastructure.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.CompressionException;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.SigningKeyResolverAdapter;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.nio.charset.StandardCharsets;
import java.security.Key;

/**
 * common 발급 JWT 검증기(JwtParser) 설정. 한 번 만들어 모든 요청이 같이 씀 (jjwt DefaultJwtParser는 만든 뒤 바뀌지 않음).
 * - 서명 키 = 설정 jwt.common.secret 문자열의 UTF-8 바이트 (common JwtProvider 발급과 같음). 키 파일 위치 = ADR-023
 * - 키가 없거나 비었거나 64바이트(HS512 최소) 미만이면 기동 실패. 예외 문구에는 설정 키 이름만 넣고 값·길이는 넣지 않음
 * - 토큰 헤더 alg를 믿지 않음: 키를 내주기 전에 alg가 HS512인지 봄 → 같은 키 바이트로 HS256 서명한 토큰·RS256 등은 거절.
 *   서명 없는 토큰(alg none)은 parseClaimsJws가 거절함
 * - zip 헤더가 있으면 거절: jjwt 0.11.5는 서명 검증 전에 본문 압축을 풀므로 압축 코덱 결정 단계에서 막음
 * - 시각 오차 허용 0 (만료 시각이 지나면 바로 거절)
 */
@Configuration
public class JwtConfig {

    private static final String COMMON_SECRET_PROPERTY = "jwt.common.secret";

    // HS512 키 최소 길이 = 512비트 (RFC 7518 3.2)
    private static final int HS512_MIN_KEY_BYTES = 64;

    @Bean
    public JwtParser commonJwtParser(Environment environment) {
        Key key = _hs512Key(environment.getProperty(COMMON_SECRET_PROPERTY));

        return Jwts.parserBuilder()
                .setSigningKeyResolver(new FixedAlgorithmKeyResolver(SignatureAlgorithm.HS512, key))
                .setCompressionCodecResolver(header -> {
                    if (header.getCompressionAlgorithm() != null) {
                        throw new CompressionException("압축된 토큰은 받지 않음");
                    }
                    return null;
                })
                .setAllowedClockSkewSeconds(0)
                .build();
    }

    // 대체값 없이 거절 (CLAUDE.md 2절): 값이 없으면 기동 실패
    private Key _hs512Key(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(COMMON_SECRET_PROPERTY + " 설정이 없거나 비어 있음");
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < HS512_MIN_KEY_BYTES) {
            throw new IllegalStateException(COMMON_SECRET_PROPERTY + " 길이가 HS512 최소 길이(64바이트)보다 짧음");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    /** 헤더 alg가 정한 알고리즘일 때만 키를 내줌. 아니면 UnsupportedJwtException (문구에 헤더 값을 넣지 않음). */
    private static final class FixedAlgorithmKeyResolver extends SigningKeyResolverAdapter {

        private final SignatureAlgorithm algorithm;

        private final Key key;

        private FixedAlgorithmKeyResolver(SignatureAlgorithm algorithm, Key key) {
            this.algorithm = algorithm;
            this.key = key;
        }

        @Override
        public Key resolveSigningKey(JwsHeader header, Claims claims) {
            return _keyFor(header);
        }

        @Override
        public Key resolveSigningKey(JwsHeader header, String plaintext) {
            return _keyFor(header);
        }

        private Key _keyFor(JwsHeader header) {
            if (!algorithm.getValue().equals(header.getAlgorithm())) {
                throw new UnsupportedJwtException("허용하지 않는 서명 알고리즘");
            }
            return key;
        }
    }
}
