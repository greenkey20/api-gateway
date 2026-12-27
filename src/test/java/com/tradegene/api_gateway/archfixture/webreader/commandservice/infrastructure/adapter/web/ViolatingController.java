package com.tradegene.api_gateway.archfixture.webreader.commandservice.infrastructure.adapter.web;

/** 규칙 자체 테스트용 위반 고정 클래스: web → Reader. */
public abstract class ViolatingController {
    abstract void use(com.tradegene.api_gateway.archfixture.webreader.commandservice.application.ports.out.FixtureReader port);
}
