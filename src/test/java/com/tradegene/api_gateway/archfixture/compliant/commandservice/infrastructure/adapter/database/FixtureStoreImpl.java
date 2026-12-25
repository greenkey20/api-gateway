package com.tradegene.api_gateway.archfixture.compliant.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureStore;
import com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.model.FixtureModel;

/** 규칙 자체 테스트용 준수 고정 클래스: 저장만 하는 StoreImpl (엔티티의 값을 읽는 것과 람다는 허용). */
public class FixtureStoreImpl implements FixtureStore {

    @Override
    public void save(FixtureModel model) {
        model.getName();
    }

    @Override
    public Runnable delete(FixtureModel model) {
        return () -> model.getName();
    }
}
