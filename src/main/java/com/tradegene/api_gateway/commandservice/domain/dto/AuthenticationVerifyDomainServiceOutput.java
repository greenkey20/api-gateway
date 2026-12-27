package com.tradegene.api_gateway.commandservice.domain.dto;

import lombok.Data;

@Data
public class AuthenticationVerifyDomainServiceOutput {

    private Long userId;            // 사용자 ID (userId 클레임, 0보다 큰 long)
    private String employeeNumber;  // 로그인 아이디 (sub 클레임)
    private String issuer;          // 검증한 규칙의 발급처 (Code.TOKEN_SOURCE_COMMON, AUTH, GATEWAY, SESSION)
}
