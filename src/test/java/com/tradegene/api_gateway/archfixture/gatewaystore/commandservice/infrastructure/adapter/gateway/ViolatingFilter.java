package com.tradegene.api_gateway.archfixture.gatewaystore.commandservice.infrastructure.adapter.gateway;

/** 규칙 자체 테스트용 위반 고정 클래스: gateway → Store. */
public abstract class ViolatingFilter {
    abstract void use(com.tradegene.api_gateway.archfixture.gatewaystore.commandservice.application.ports.out.FixtureStore port);
}
