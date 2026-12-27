package com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ApiRegisterResponse {

    private Long apiId;                  // 라우트 번호
    private String apiIdentification;    // 라우트 식별자
    private String apiName;              // 라우트 이름
}
