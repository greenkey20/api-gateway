package com.tradegene.api_gateway.archfixture.configreader.commandservice.infrastructure.config;

/** 규칙 자체 테스트용 위반 고정 클래스: config → Reader. */
public abstract class ViolatingConfig {
    abstract void use(com.tradegene.api_gateway.archfixture.configreader.commandservice.application.ports.out.FixtureReader port);
}
