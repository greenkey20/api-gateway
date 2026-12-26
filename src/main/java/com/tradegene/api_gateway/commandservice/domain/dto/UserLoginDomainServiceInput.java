package com.tradegene.api_gateway.commandservice.domain.dto;

import lombok.Data;
import lombok.ToString;

@Data
public class UserLoginDomainServiceInput {

    private String userDefinedField;  // 로그인 아이디
    @ToString.Exclude
    private String password;  // 비밀번호 (로그·toString에 남기지 않음)
    private String loginIpAddress;  // 접속 IPv4 주소. 알 수 없으면 null
}
