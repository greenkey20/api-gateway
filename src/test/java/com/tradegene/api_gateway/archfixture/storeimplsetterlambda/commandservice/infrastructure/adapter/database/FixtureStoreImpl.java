package com.tradegene.api_gateway.archfixture.storeimplsetterlambda.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplsetterlambda.commandservice.domain.model.FixtureModel;

/** 규칙 자체 테스트용 위반 고정 클래스: 람다 안에서 엔티티의 setter를 부르는 StoreImpl. */
public class FixtureStoreImpl {

    public Runnable save(FixtureModel model) {
        return () -> model.setName("a");
    }
}
