package com.tradegene.api_gateway.archfixture.compliant.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.List;

/** 규칙 자체 테스트용 준수 고정 클래스: snake_case 응답 DTO와 중첩 Row (adapter.dto는 final 필드 규칙 대상이 아님). 중첩 enum은 칸이 없어 대상이 아님. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class FixtureResponse {
    private String fixtureName;
    private List<Row> grid;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Row {
        private String fixtureName;
    }

    public enum Kind {
        ONE
    }
}
