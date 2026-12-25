package com.tradegene.api_gateway.archfixture.storeimplsetter.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplsetter.commandservice.domain.model.FixtureModel;

/** 규칙 자체 테스트용 위반 고정 클래스: save 안에서 엔티티의 setter를 부르는 StoreImpl. */
public class FixtureStoreImpl {

    public void save(FixtureModel model) {
        model.setName("a");
    }
}
