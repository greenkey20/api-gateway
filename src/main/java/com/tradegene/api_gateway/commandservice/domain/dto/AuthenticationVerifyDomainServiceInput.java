package com.tradegene.api_gateway.commandservice.domain.dto;

import com.tradegene.api_gateway.commandservice.domain.code.TokenSourceCode;
import lombok.Data;
import lombok.ToString;

@Data
public class AuthenticationVerifyDomainServiceInput {

    @ToString.Exclude
    private String token;       // 검증할 JWT 원문 (로그·toString에 남기지 않음)
    private TokenSourceCode source; // 토큰을 꺼낸 곳 (test_token·jwt_token 쿠키, Authorization Bearer)
}
