package com.tradegene.api_gateway.archfixture.valueconstructor.commandservice.infrastructure.adapter.gateway;

import org.springframework.beans.factory.annotation.Value;

/** 규칙 자체 테스트용 위반 고정 클래스: 생성자 인자로 받은 설정 값 (스테레오타입 애노테이션 없음). */
public class ViolatingFilter {
    private final String value;

    public ViolatingFilter(@Value("${fixture.value}") String value) {
        this.value = value;
    }
}
