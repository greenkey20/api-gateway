package com.tradegene.api_gateway.archfixture.storeimplexception.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplexception.exception.DomainException;

/** 규칙 자체 테스트용 위반 고정 클래스: DomainException을 던지는 StoreImpl. */
public class FixtureStoreImpl {

    public void save(String name) {
        if (name == null) {
            throw new DomainException();
        }
    }
}
