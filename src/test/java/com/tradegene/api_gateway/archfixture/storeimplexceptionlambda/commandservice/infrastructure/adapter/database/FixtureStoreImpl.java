package com.tradegene.api_gateway.archfixture.storeimplexceptionlambda.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplexceptionlambda.exception.DomainException;

import java.util.function.Supplier;

/** 규칙 자체 테스트용 위반 고정 클래스: 람다 안에서 DomainException을 만드는 StoreImpl. */
public class FixtureStoreImpl {

    public Supplier<RuntimeException> save() {
        return () -> new DomainException();
    }
}
