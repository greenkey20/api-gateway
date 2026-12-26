package com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;
import lombok.ToString;

/** common POST /api/user/login 요청 본문. */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CommonLoginRequest {

    private String userDefinedField;  // 로그인 아이디
    @ToString.Exclude
    private String password;  // 비밀번호 (로그·toString에 남기지 않음)
    private String ldapLoginYn;  // LDAP 로그인 여부. 없으면 common이 오류를 냄
}
