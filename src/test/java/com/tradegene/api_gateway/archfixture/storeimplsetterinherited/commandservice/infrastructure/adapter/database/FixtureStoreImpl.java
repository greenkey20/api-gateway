package com.tradegene.api_gateway.archfixture.storeimplsetterinherited.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplsetterinherited.commandservice.domain.model.FixtureModel;

/** 규칙 자체 테스트용 위반 고정 클래스: 엔티티가 상속한 setter를 부르는 StoreImpl. */
public class FixtureStoreImpl {

    public void save(FixtureModel model) {
        model.setName("a");
    }
}
