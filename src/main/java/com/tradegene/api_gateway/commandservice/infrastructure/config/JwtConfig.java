package com.tradegene.api_gateway.commandservice.infrastructure.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.CompressionException;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.JwtParserBuilder;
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
 * 발급처별 JWT 검증기(JwtParser) 설정: commonJwtParser(HS512)·authJwtParser(HS256). 한 번 만들어 모든 요청이 같이 씀
 * (jjwt DefaultJwtParser는 만든 뒤 바뀌지 않음). 운영 키·클레임이 같다고 가정하지 않으므로 발급처마다 설정을 따로 둠 (CLAUDE.md 3절).
 * - 서명 키 = 설정 문자열의 UTF-8 바이트 (common·auth JwtProvider 발급과 같음). common = jwt.common.secret, auth = jwt.auth.secret. 키 파일 위치 = ADR-023
 * - 키가 없거나 비었거나 알고리즘 최소 길이(HS512 64바이트·HS256 32바이트) 미만이면 기동 실패.
 *   auth 기대 발급자(jwt.auth.issuer)가 없거나 비어도 기동 실패. 예외 문구에는 설정 키 이름만 넣고 값·길이는 넣지 않음
 * - 토큰 헤더 alg를 믿지 않음: 키를 내주기 전에 alg가 발급처 알고리즘인지 봄 → 같은 키 바이트로 다른 HMAC 알고리즘으로 서명한 토큰·RS256 등은 거절.
 *   서명 없는 토큰(alg none)은 parseClaimsJws가 거절함
 * - auth는 iss가 기대 발급자와 같아야 함 (requireIssuer: 없으면 MissingClaimException, 다르면 IncorrectClaimException)
 * - zip 헤더가 있으면 거절: jjwt 0.11.5는 서명 검증 전에 본문 압축을 풀므로 압축 코덱 결정 단계에서 막음
 * - 시각 오차 허용 0 (만료 시각이 지나면 바로 거절)
 */
@Configuration
public class JwtConfig {

    private static final String COMMON_SECRET_PROPERTY = "jwt.common.secret";

    private static final String AUTH_SECRET_PROPERTY = "jwt.auth.secret";

    private static final String AUTH_ISSUER_PROPERTY = "jwt.auth.issuer";

    // HS512 키 최소 길이 = 512비트 (RFC 7518 3.2)
    private static final int HS512_MIN_KEY_BYTES = 64;

    // HS256 키 최소 길이 = 256비트 (RFC 7518 3.2)
    private static final int HS256_MIN_KEY_BYTES = 32;

    @Bean
    public JwtParser commonJwtParser(Environment environment) {
        Key key = _hmacKey(COMMON_SECRET_PROPERTY, environment.getProperty(COMMON_SECRET_PROPERTY),
                SignatureAlgorithm.HS512, HS512_MIN_KEY_BYTES);

        return _parserBuilder(SignatureAlgorithm.HS512, key)
                .build();
    }

    @Bean
    public JwtParser authJwtParser(Environment environment) {
        Key key = _hmacKey(AUTH_SECRET_PROPERTY, environment.getProperty(AUTH_SECRET_PROPERTY),
                SignatureAlgorithm.HS256, HS256_MIN_KEY_BYTES);
        String issuer = _issuer(environment.getProperty(AUTH_ISSUER_PROPERTY));

        return _parserBuilder(SignatureAlgorithm.HS256, key)
                .requireIssuer(issuer)
                .build();
    }

    // 알고리즘 고정·zip 거절·시각 오차 0은 두 발급처 공통
    private JwtParserBuilder _parserBuilder(SignatureAlgorithm algorithm, Key key) {
        return Jwts.parserBuilder()
                .setSigningKeyResolver(new FixedAlgorithmKeyResolver(algorithm, key))
                .setCompressionCodecResolver(header -> {
                    if (header.getCompressionAlgorithm() != null) {
                        throw new CompressionException("압축된 토큰은 받지 않음");
                    }
                    return null;
                })
                .setAllowedClockSkewSeconds(0);
    }

    // 대체값 없이 거절 (CLAUDE.md 2절): 값이 없으면 기동 실패
    private Key _hmacKey(String property, String secret, SignatureAlgorithm algorithm, int minKeyBytes) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(property + " 설정이 없거나 비어 있음");
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < minKeyBytes) {
            throw new IllegalStateException(property + " 길이가 " + algorithm.getValue() + " 최소 길이("
                    + minKeyBytes + "바이트)보다 짧음");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    // 대체값 없이 거절 (CLAUDE.md 2절): 값이 없으면 기동 실패. 값은 다듬지 않고 그대로 비교함
    private String _issuer(String issuer) {
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException(AUTH_ISSUER_PROPERTY + " 설정이 없거나 비어 있음");
        }
        return issuer;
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
