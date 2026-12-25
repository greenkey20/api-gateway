package com.tradegene.api_gateway.archfixture.storeimplsetterbase.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplsetterbase.base.BaseEntity;

/** 규칙 자체 테스트용 위반 고정 클래스: BaseEntity로 받아 setter를 부르는 StoreImpl. */
public class FixtureStoreImpl {

    public void save(BaseEntity model) {
        model.setName("a");
    }
}
