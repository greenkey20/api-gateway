package com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.dto;

import java.util.List;

/** 규칙 자체 테스트용 준수 고정 클래스: 엔티티 대신 중첩 Row에 칸을 옮겨 담은 domain.dto. */
public class FixtureDomainServiceInput {
    private List<Row> grid;

    public static class Row {
        private String name;
    }
}
