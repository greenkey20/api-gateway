package com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;
import lombok.ToString;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class UserLoginRequest {

    private String userDefinedField;  // 사번
    @ToString.Exclude
    private String password;  // 비밀번호 (로그·toString에 남기지 않음)
}
