package com.tradegene.api_gateway.archfixture.valuemethod.commandservice.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;

/** 규칙 자체 테스트용 위반 고정 클래스: 메서드 인자로 받은 설정 값 (스테레오타입 애노테이션 없음). */
public class ViolatingConfig {
    public String bean(@Value("${fixture.value}") String value) {
        return value;
    }
}
