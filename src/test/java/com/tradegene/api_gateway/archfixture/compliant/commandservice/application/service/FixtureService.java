package com.tradegene.api_gateway.archfixture.compliant.commandservice.application.service;

/** 규칙 자체 테스트용 준수 고정 클래스: application.service → ports.out·domain (허용), 필드는 private final + 생성자. */
public class FixtureService {
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureReader reader;
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.service.FixtureDomainService domainService;

    public FixtureService(com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureReader reader,
            com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.service.FixtureDomainService domainService) {
        this.reader = reader;
        this.domainService = domainService;
    }
}
