package com.tradegene.api_gateway.archfixture.transactionaldomain.commandservice.domain.service;

import org.springframework.transaction.annotation.Transactional;

/** 규칙 자체 테스트용 위반 고정 클래스: domain.service 메서드의 @Transactional. */
public abstract class ViolatingDomainService {

    @Transactional
    public void save() {
    }
}
