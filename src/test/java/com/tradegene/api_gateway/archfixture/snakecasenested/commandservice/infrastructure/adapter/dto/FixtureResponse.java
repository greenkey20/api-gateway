package com.tradegene.api_gateway.archfixture.snakecasenested.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.List;

/** 규칙 자체 테스트용 위반 고정 클래스: @JsonNaming이 없는 중첩 Row. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class FixtureResponse {
    private List<Row> grid;

    public static class Row {
        private String fixtureName;
    }
}
