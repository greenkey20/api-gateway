package com.tradegene.api_gateway.commandservice.infrastructure.config;

import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEDecrypter;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectDecrypter;
import com.nimbusds.jose.crypto.DirectEncrypter;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.utils.CommonUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.CompressionException;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.JwtParserBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.SigningKeyResolverAdapter;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.HKDFBytesGenerator;
import org.bouncycastle.crypto.params.HKDFParameters;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.text.ParseException;
import java.util.Map;

/**
 * 발급처별 JWT 검증기(JwtParser) 설정: commonJwtParser(HS512)·authJwtParser(HS256)·gatewayJwtParser(HS384). 한 번 만들어 모든 요청이 같이 씀
 * (jjwt DefaultJwtParser는 만든 뒤 바뀌지 않음). 운영 키·클레임이 같다고 가정하지 않으므로 발급처마다 설정을 따로 둠 (CLAUDE.md 3절).
 * - 서명 키 = 설정 문자열의 UTF-8 바이트 (common·auth JwtProvider 발급과 같음). common = jwt.common.secret, auth = jwt.auth.secret. 키 파일 위치 = ADR-023
 *   게이트웨이 = jwt.gateway.secret. 발급(GatewayTokenDomainService)과 확인이 같은 키 빈(gatewayJwtKey)을 씀 (ADR-033)
 * - 키가 없거나 비었거나 알고리즘 최소 길이(HS512 64바이트·HS384 48바이트·HS256 32바이트) 미만이면 기동 실패.
 *   auth 기대 발급자(jwt.auth.issuer)가 없거나 비어도 기동 실패.
 *   서명 키는 예외 문구에 나오지 않게 Environment로 읽고, 문구에는 설정 키 이름만 넣음 (값·길이는 넣지 않음, ADR-018)
 * - 토큰 헤더 alg를 믿지 않음: 키를 내주기 전에 alg가 발급처 알고리즘인지 봄 → 같은 키 바이트로 다른 HMAC 알고리즘으로 서명한 토큰·RS256 등은 거절.
 *   서명 없는 토큰(alg none)은 parseClaimsJws가 거절함
 * - auth·게이트웨이는 iss가 기대 발급자와 같아야 함 (requireIssuer: 없으면 MissingClaimException, 다르면 IncorrectClaimException)
 * - zip 헤더가 있으면 거절: jjwt 0.11.5는 서명 검증 전에 본문 압축을 풀므로 압축 코덱 결정 단계에서 막음
 * - 시각 오차 허용 0 (만료 시각이 지나면 바로 거절)
 * 웹 세션 쿠키(JWE)는 webSessionDecrypter가 풂 (ADR-035). 키 = 화면의 NEXTAUTH_SECRET(jwt.web-session.secret)에서 NextAuth와 같은 방법으로 만듦.
 * 값이 없거나 비면 기동 실패. 길이는 보지 않음 (NextAuth도 정하지 않음)
 */
@Configuration
public class JwtConfig {

    private static final String COMMON_SECRET_PROPERTY = "jwt.common.secret";

    private static final String AUTH_SECRET_PROPERTY = "jwt.auth.secret";

    private static final String AUTH_ISSUER_PROPERTY = "jwt.auth.issuer";

    private static final String GATEWAY_SECRET_PROPERTY = "jwt.gateway.secret";

    private static final String WEB_SESSION_SECRET_PROPERTY = "jwt.web-session.secret";

    // NextAuth가 세션 키를 만들 때 쓰는 고정 문구
    private static final String WEB_SESSION_KEY_INFO = "NextAuth.js Generated Encryption Key";

    // A256GCM 키 길이
    private static final int WEB_SESSION_KEY_BYTES = 32;

    // 헤더·본문이 빈 JSON 객체인 토큰
    private static final String EMPTY_TOKEN = "e30.e30.e30";

    // HS512 키 최소 길이 = 512비트 (RFC 7518 3.2)
    private static final int HS512_MIN_KEY_BYTES = 64;

    // HS384 키 최소 길이 = 384비트 (RFC 7518 3.2)
    private static final int HS384_MIN_KEY_BYTES = 48;

    // HS256 키 최소 길이 = 256비트 (RFC 7518 3.2)
    private static final int HS256_MIN_KEY_BYTES = 32;

    @Value("${jwt.auth.issuer}")
    private String authIssuer;

    @Bean
    public JwtParser commonJwtParser(Environment environment) {
        Key key = _hmacKey(COMMON_SECRET_PROPERTY, _required(environment, COMMON_SECRET_PROPERTY),
                SignatureAlgorithm.HS512, HS512_MIN_KEY_BYTES);

        return _prepare(_parserBuilder(SignatureAlgorithm.HS512, key)
                .build());
    }

    @Bean
    public JwtParser authJwtParser(Environment environment) {
        Key key = _hmacKey(AUTH_SECRET_PROPERTY, _required(environment, AUTH_SECRET_PROPERTY),
                SignatureAlgorithm.HS256, HS256_MIN_KEY_BYTES);
        _checkRequired(AUTH_ISSUER_PROPERTY, authIssuer);

        return _prepare(_parserBuilder(SignatureAlgorithm.HS256, key)
                .requireIssuer(authIssuer)
                .build());
    }

    /** 게이트웨이 토큰 서명 키 (발급·확인 공용). */
    @Bean
    public Key gatewayJwtKey(Environment environment) {
        return _hmacKey(GATEWAY_SECRET_PROPERTY, _required(environment, GATEWAY_SECRET_PROPERTY),
                SignatureAlgorithm.HS384, HS384_MIN_KEY_BYTES);
    }

    @Bean
    public JwtParser gatewayJwtParser(Key gatewayJwtKey) {
        return _prepare(_parserBuilder(SignatureAlgorithm.HS384, gatewayJwtKey)
                .requireIssuer(Code.GATEWAY_TOKEN_ISSUER)
                .build());
    }

    /** 웹 세션 쿠키 해독기 (여러 스레드가 같이 써도 됨). 암호 방식(dir·A256GCM)과 내용은 AuthenticationDomainService가 확인함. */
    @Bean
    public JWEDecrypter webSessionDecrypter(Environment environment) {
        byte[] key = _webSessionKey(_required(environment, WEB_SESSION_SECRET_PROPERTY));
        try {
            JWEDecrypter decrypter = new DirectDecrypter(key);
            _prepare(decrypter, key);
            return decrypter;
        } catch (JOSEException | ParseException e) {
            throw new IllegalStateException("웹 세션 쿠키 해독기를 준비하지 못함", e);
        }
    }

    // HKDF-SHA256 (RFC 5869), salt는 빈 값
    private byte[] _webSessionKey(String secret) {
        HKDFBytesGenerator generator = new HKDFBytesGenerator(new SHA256Digest());
        generator.init(new HKDFParameters(secret.getBytes(StandardCharsets.UTF_8), new byte[0],
                WEB_SESSION_KEY_INFO.getBytes(StandardCharsets.UTF_8)));
        byte[] key = new byte[WEB_SESSION_KEY_BYTES];
        generator.generateBytes(key, 0, key.length);
        return key;
    }

    // 첫 쿠키를 풀 때 암호 제공자와 JSON 변환기가 준비되며 이벤트 루프를 붙잡을 수 있음 → 기동할 때 빈 내용을 한 번 암호화하고 풀어 봄
    private void _prepare(JWEDecrypter decrypter, byte[] key) throws JOSEException, ParseException {
        JWEObject empty = new JWEObject(new JWEHeader(JWEAlgorithm.DIR, EncryptionMethod.A256GCM), new Payload(Map.of()));
        empty.encrypt(new DirectEncrypter(key));
        JWEObject parsed = JWEObject.parse(empty.serialize());
        parsed.decrypt(decrypter);
        if (parsed.getPayload().toJSONObject() == null) {
            throw new IllegalStateException("웹 세션 쿠키 해독기를 준비하지 못함");
        }
    }

    // 첫 토큰을 읽을 때 jjwt의 JSON 변환기가 한 번 준비되고, 그동안 다른 이벤트 루프 스레드는 잠금을 기다림
    // → 기동할 때 내용이 빈 토큰을 읽혀 미리 준비함 (alg가 없어 항상 거절됨)
    private JwtParser _prepare(JwtParser parser) {
        try {
            parser.parseClaimsJws(EMPTY_TOKEN);
        } catch (JwtException | IllegalArgumentException e) {
            return parser;
        }
        throw new IllegalStateException("빈 토큰을 통과시키는 JwtParser");
    }

    // 알고리즘 고정·zip 거절·시각 오차 0은 세 발급처 공통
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

    // 대체값 없이 거절 (CLAUDE.md 2절): 값이 없으면 기동 실패. 값은 다듬지 않고 그대로 돌려줌.
    // 값 안의 ${이름}을 풀지 못한 예외의 문구에는 키 값이 들어 있어 원인으로 붙이지 않음
    private String _required(Environment environment, String property) {
        String value;
        try {
            value = environment.getProperty(property);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(property + " 설정 값 안의 ${…}를 읽지 못함");
        }
        _checkRequired(property, value);
        return value;
    }

    private void _checkRequired(String property, String value) {
        if (CommonUtil.isNullOrBlank(value)) {
            throw new IllegalStateException(property + " 설정이 없거나 비어 있음");
        }
    }

    private Key _hmacKey(String property, String secret, SignatureAlgorithm algorithm, int minKeyBytes) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < minKeyBytes) {
            throw new IllegalStateException(property + " 길이가 " + algorithm.getValue() + " 최소 길이("
                    + minKeyBytes + "바이트)보다 짧음");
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
