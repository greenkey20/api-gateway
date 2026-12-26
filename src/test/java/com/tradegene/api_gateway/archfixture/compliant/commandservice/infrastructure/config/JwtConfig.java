package com.tradegene.api_gateway.archfixture.compliant.commandservice.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;

/** 규칙 자체 테스트용 준수 고정 클래스: 설정 값은 @Value 필드로, 비밀은 Environment로 읽음 (허용). */
public class JwtConfig {
    @Value("${fixture.value}")
    private String value;

    public String secret(Environment environment) {
        return environment.getProperty("fixture.secret");
    }
}
