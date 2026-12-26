package com.tradegene.api_gateway.archfixture.qualifier.commandservice.domain.service;

import org.springframework.beans.factory.annotation.Qualifier;

/** 규칙 자체 테스트용 위반 고정 클래스: 생성자 인자의 @Qualifier (스테레오타입 애노테이션 없음). */
public class ViolatingDomainService {
    private final Object parser;

    public ViolatingDomainService(@Qualifier("commonParser") Object parser) {
        this.parser = parser;
    }
}
