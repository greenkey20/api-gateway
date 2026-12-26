package com.tradegene.api_gateway.commandservice.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.tradegene.api_gateway.commandservice.domain.dto.GatewayTokenIssueDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.GatewayTokenIssueDomainServiceOutput;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.TestJwtTokens;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/** 게이트웨이 토큰 서명 단위 테스트: 클레임 6개·유효 시간 10시간·HS384·jti 고유. */
class GatewayTokenDomainServiceTest {

    private final Key key = Keys.hmacShaKeyFor(TestJwtTokens.GATEWAY_TEST_SECRET.getBytes(StandardCharsets.UTF_8));

    private final GatewayTokenDomainService domainService = new GatewayTokenDomainService(key);

    private GatewayTokenIssueDomainServiceOutput issue() {
        return domainService.issue(input(42L, "E12345"));
    }

    private static GatewayTokenIssueDomainServiceInput input(Long userId, String employeeNumber) {
        GatewayTokenIssueDomainServiceInput input = new GatewayTokenIssueDomainServiceInput();
        input.setUserId(userId);
        input.setEmployeeNumber(employeeNumber);
        return input;
    }

    @Test
    @DisplayName("사용자 ID나 로그인 아이디가 비면 토큰을 만들지 않고 0001로 거절")
    void 입력이_비면_거절() {
        for (GatewayTokenIssueDomainServiceInput input : List.of(input(null, "E12345"), input(0L, "E12345"), input(42L, null), input(42L, " "))) {
            assertThatThrownBy(() -> domainService.issue(input)).isInstanceOfSatisfying(DomainException.class,
                    e -> assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0001));
        }
    }

    private Jws<Claims> parse(String token) {
        return Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token);
    }

    @Test
    @DisplayName("클레임은 iss·sub·userId·jti·iat·exp 6개이고 알고리즘은 HS384, exp는 iat의 10시간 뒤")
    void 클레임_6개와_10시간() {
        Instant before = Instant.now().minusSeconds(1);
        GatewayTokenIssueDomainServiceOutput output = issue();
        Jws<Claims> jws = parse(output.getToken());
        Claims claims = jws.getBody();

        assertThat(jws.getHeader().getAlgorithm()).isEqualTo("HS384");
        assertThat(claims).containsOnlyKeys("iss", "sub", "userId", "jti", "iat", "exp");
        assertThat(claims.getIssuer()).isEqualTo("api-gateway");
        assertThat(claims.getSubject()).isEqualTo("E12345");
        assertThat(claims.get("userId")).isEqualTo("42");
        assertThat(claims.getId()).isNotBlank();
        assertThat(claims.getIssuedAt().toInstant()).isBetween(before, Instant.now());
        assertThat(Duration.between(claims.getIssuedAt().toInstant(), claims.getExpiration().toInstant()))
                .isEqualTo(Duration.ofHours(10));
        assertThat(output.getExpiresIn()).isEqualTo(36000L);
    }

    @Test
    @DisplayName("같은 사용자에게 다시 발행해도 jti가 다름")
    void jti_매번_다름() {
        assertThat(parse(issue().getToken()).getBody().getId()).isNotEqualTo(parse(issue().getToken()).getBody().getId());
    }

    @Test
    @DisplayName("출력 DTO의 toString에 토큰이 나오지 않음")
    void 출력_toString에_토큰_없음() {
        GatewayTokenIssueDomainServiceOutput output = issue();

        assertThat(output.toString()).doesNotContain(output.getToken());
    }
}
