package com.tradegene.api_gateway.commandservice.domain.dto;

import lombok.Data;

@Data
public class ApiRegisterDomainServiceOutput {

    private Long apiId;                  // 라우트 번호
    private String apiIdentification;    // 라우트 식별자
    private String apiName;              // 라우트 이름
}
