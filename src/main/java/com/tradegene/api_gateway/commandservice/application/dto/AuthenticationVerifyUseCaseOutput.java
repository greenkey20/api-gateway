package com.tradegene.api_gateway.commandservice.application.dto;

import lombok.Data;

@Data
public class AuthenticationVerifyUseCaseOutput {

    private Long userId;            // 사용자 ID (common 토큰 userId 클레임) → 하위 헤더 user_id
    private String employeeNumber;  // 로그인 아이디 (common 토큰 sub) → 하위 헤더 employee_number
    private String issuer;          // 검증한 규칙의 발급처 (Code.TOKEN_SOURCE_COMMON, AUTH, GATEWAY, SESSION)
}
