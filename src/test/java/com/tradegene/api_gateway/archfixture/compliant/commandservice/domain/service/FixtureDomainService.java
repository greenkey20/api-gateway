package com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.service;

/** 규칙 자체 테스트용 준수 고정 클래스: domain → application.dto·ports.out·domain (허용), 필드는 private final + 생성자. */
public class FixtureDomainService {
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.application.dto.FixtureUseCaseInput input;
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureReader reader;
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.model.FixtureModel model;

    public FixtureDomainService(com.tradegene.api_gateway.archfixture.compliant.commandservice.application.dto.FixtureUseCaseInput input,
            com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureReader reader,
            com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.model.FixtureModel model) {
        this.input = input;
        this.reader = reader;
        this.model = model;
    }
}
