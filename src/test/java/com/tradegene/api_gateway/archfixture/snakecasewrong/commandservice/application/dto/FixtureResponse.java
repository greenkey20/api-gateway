package com.tradegene.api_gateway.archfixture.snakecasewrong.commandservice.application.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/** 규칙 자체 테스트용 위반 고정 클래스: SnakeCaseStrategy가 아닌 @JsonNaming. */
@JsonNaming(PropertyNamingStrategies.KebabCaseStrategy.class)
public class FixtureResponse {
    private String fixtureName;
}
