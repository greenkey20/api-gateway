package com.tradegene.api_gateway.archfixture.environmentuse.commandservice.infrastructure.config;

import org.springframework.core.env.Environment;

/** 규칙 자체 테스트용 위반 고정 클래스: 비밀이 아닌 설정을 Environment로 읽음 (스테레오타입 애노테이션 없음). */
public class ViolatingConfig {
    public String bean(Environment environment) {
        return environment.getProperty("fixture.value");
    }
}
