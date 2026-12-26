package com.tradegene.api_gateway.commandservice.domain.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.GatewayTokenIssueDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.GatewayTokenIssueDomainServiceOutput;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.utils.CommonUtil;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.SerializationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.security.Key;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

/**
 * 게이트웨이 토큰 서명 (ADR-033): HS384, 유효 시간 10시간.
 * 클레임 = iss(게이트웨이)·sub(로그인 아이디)·userId(사용자 ID 문자열, common 토큰과 같은 모양)·jti(임의 고유 값)·iat·exp.
 * 확인은 AuthenticationDomainService가 함. 서명은 CPU 계산이고, jti 난수는 운영체제 난수원에서 읽음 (리눅스 /dev/urandom, 기다리지 않음).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatewayTokenDomainService {

    // 웹 세션 유효 시간과 같음
    private static final Duration VALIDITY = Duration.ofHours(10);

    private static final String CLAIM_USER_ID = "userId";

    // 토큰 헤더·클레임을 JSON으로 바꿀 때 씀. 설정을 바꾸지 않으므로 여러 스레드가 같이 써도 됨
    private static final ObjectMapper JSON_WRITER = new ObjectMapper();

    private final Key gatewayJwtKey;

    public GatewayTokenIssueDomainServiceOutput issue(GatewayTokenIssueDomainServiceInput input) {
        /* =================================================================
         * 1. 입력값 검증
         * ================================================================= */
        _checkIssueInput(input);

        /* =================================================================
         * 4. 컴포넌트 호출 (서명)
         * ================================================================= */
        Instant issuedAt = Instant.now();
        String token = Jwts.builder()
                // 직접 넘기지 않으면 jjwt 0.11.5가 서명할 때마다 ServiceLoader로 jar 파일을 읽음 → 이벤트 루프 블로킹
                .serializeToJsonWith(this::_toJson)
                .setIssuer(Code.GATEWAY_TOKEN_ISSUER)
                .setSubject(input.getEmployeeNumber())
                .claim(CLAIM_USER_ID, String.valueOf(input.getUserId()))
                .setId(UUID.randomUUID().toString())
                .setIssuedAt(Date.from(issuedAt))
                .setExpiration(Date.from(issuedAt.plus(VALIDITY)))
                .signWith(gatewayJwtKey, SignatureAlgorithm.HS384)
                .compact();

        /* =================================================================
         * 5. 출력값 조립
         * ================================================================= */
        GatewayTokenIssueDomainServiceOutput output = new GatewayTokenIssueDomainServiceOutput();
        output.setToken(token);
        output.setExpiresIn(VALIDITY.toSeconds());
        return output;
    }

    private void _checkIssueInput(GatewayTokenIssueDomainServiceInput input) {
        // 사용자 ID
        if (CommonUtil.isNullOrZero(input.getUserId())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "사용자 ID");
        }

        // 로그인 아이디
        if (CommonUtil.isNullOrBlank(input.getEmployeeNumber())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "아이디");
        }
    }

    /** 원인 예외 문구에는 클레임이 들어갈 수 있어 넘기지 않음 */
    private byte[] _toJson(Map<String, ?> values) {
        try {
            return JSON_WRITER.writeValueAsBytes(values);
        } catch (JsonProcessingException e) {
            throw new SerializationException("게이트웨이 토큰을 JSON으로 바꾸지 못함");
        }
    }
}
