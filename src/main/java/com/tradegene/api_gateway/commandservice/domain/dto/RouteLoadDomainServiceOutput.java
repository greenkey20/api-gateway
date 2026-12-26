package com.tradegene.api_gateway.commandservice.domain.dto;

import lombok.Data;

import java.net.URI;
import java.util.List;

@Data
public class RouteLoadDomainServiceOutput {

    private List<Row> grid;  // 라우트를 고르는 순서대로

    @Data
    public static class Row {

        private String routeId;  // 라우트 이름 (접근 로그와 지표의 route)
        private List<String> predicates;  // 라우트를 고르는 조건 (Path, Method)
        private List<String> filters;  // 전달하기 전에 적용할 필터
        private URI uri;  // 하위 서비스 주소
        private Integer order;  // 고르는 순서 (작은 값 먼저)
    }
}
