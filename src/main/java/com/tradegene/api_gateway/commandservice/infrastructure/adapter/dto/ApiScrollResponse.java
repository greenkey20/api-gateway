package com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.tradegene.api_gateway.base.ScrollPagingResponseDto;
import lombok.Data;

import java.util.List;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ApiScrollResponse extends ScrollPagingResponseDto {

    private List<Row> grid;

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Row {

        private Long apiId;                  // 라우트 번호
        private String apiIdentification;    // 라우트 식별자
        private String apiName;              // 라우트 이름
        private String httpMethod;           // HTTP 메서드 (서비스 단위는 ALL)
        private String requestPath;          // 게이트웨이가 받을 요청 경로
        private String serviceName;          // 요청을 전달할 하위 서비스 이름
    }
}
