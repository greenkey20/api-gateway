package com.tradegene.api_gateway.commandservice.application.dto;

import lombok.Data;
import lombok.ToString;

@Data
public class AuthenticationVerifyUseCaseInput {

    @ToString.Exclude
    private String token;       // 검증할 JWT 원문 (로그·toString에 남기지 않음)
}
