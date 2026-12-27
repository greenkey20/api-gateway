package com.tradegene.api_gateway.archfixture.compliant.commandservice.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 규칙 자체 테스트용 준수 고정 클래스: application.service → ports.out의 Client, domain (허용), 필드는 private final + 생성자. abstract는 테스트 컨텍스트가 빈으로 등록하지 않게 하기 위함. */
@Service
public abstract class FixtureService
        implements com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.in.FixtureUseCase {
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureClient client;
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.service.FixtureDomainService domainService;

    public FixtureService(com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureClient client,
            com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.service.FixtureDomainService domainService) {
        this.client = client;
        this.domainService = domainService;
    }

    /** @Transactional은 application.service에만 허용 */
    @Transactional
    public void save() {
    }
}
