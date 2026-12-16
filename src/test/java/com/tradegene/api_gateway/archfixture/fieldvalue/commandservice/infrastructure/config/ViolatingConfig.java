package com.tradegene.api_gateway.archfixture.fieldvalue.commandservice.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;

/** 규칙 자체 테스트용 위반 고정 클래스: @Value 필드 주입 (스테레오타입 애노테이션 없음). */
public class ViolatingConfig {
    @Value("${fixture.value}")
    private String value;
}
