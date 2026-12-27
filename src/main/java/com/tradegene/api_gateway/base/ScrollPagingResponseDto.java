package com.tradegene.api_gateway.base;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/** 목록 조회(scroll) 응답의 공통 칸 (starter ScrollPagingResponseDto와 같은 이름과 모양, starter 의존 없음). */
@Data
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ScrollPagingResponseDto {

    private long totalElements;             // 이번에 돌려주는 건수 (전체 건수가 아님)
    private boolean hasNext;                // 다음 행이 더 있는지
}
