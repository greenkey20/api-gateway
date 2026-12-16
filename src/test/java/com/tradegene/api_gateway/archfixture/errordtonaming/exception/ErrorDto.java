package com.tradegene.api_gateway.archfixture.errordtonaming.exception;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/** 규칙 자체 테스트용 위반 고정 클래스: @JsonNaming을 붙인 ErrorDto. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ErrorDto {
    private String errorCode;
}
