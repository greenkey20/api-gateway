package com.tradegene.api_gateway.commandservice.domain.dto;

import lombok.Data;
import lombok.ToString;

@Data
public class UserLoginDomainServiceOutput {

    @ToString.Exclude
    private String accessToken;  // 게이트웨이 토큰 (로그·toString에 남기지 않음)
    private Long expiresIn;  // 유효 시간 (초)
    private Long userId;  // 사용자 ID
}
