package com.tradegene.api_gateway.archfixture.compliant.commandservice.infrastructure.config;

/** 규칙 자체 테스트용 준수 고정 클래스: Store를 쓰도록 허용한 설정 클래스. */
public abstract class RouteConfig {
    abstract void use(com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureStore store);
}
