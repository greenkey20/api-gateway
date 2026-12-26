package com.tradegene.api_gateway.commandservice.domain.dto;

import lombok.Data;

@Data
public class GatewayTokenIssueDomainServiceInput {

    private Long userId;  // 사용자 ID → userId 클레임
    private String employeeNumber;  // 로그인 아이디 → sub 클레임
}
