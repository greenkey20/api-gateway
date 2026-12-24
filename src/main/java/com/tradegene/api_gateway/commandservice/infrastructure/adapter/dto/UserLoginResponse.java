package com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;
import lombok.ToString;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class UserLoginResponse {

    @ToString.Exclude
    private String accessToken;  // 게이트웨이 토큰 (로그·toString에 남기지 않음)
    private String tokenType;  // Authorization 헤더에 쓰는 방식 (Bearer)
    private Long expiresIn;  // 유효 시간 (초)
    private Long userId;  // 사용자 ID
}
