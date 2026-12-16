package com.tradegene.api_gateway.archfixture.compliant.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/** 규칙 자체 테스트용 준수 고정 클래스: snake_case 응답 DTO (adapter.dto는 final 필드 규칙 대상이 아님). */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class FixtureResponse {
    private String fixtureName;
}
