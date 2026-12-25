package com.tradegene.api_gateway.archfixture.storeimplsetterreference.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplsetterreference.commandservice.domain.model.FixtureModel;

import java.util.function.Consumer;

/** 규칙 자체 테스트용 위반 고정 클래스: 엔티티의 setter를 메서드 참조로 쓰는 StoreImpl. */
public class FixtureStoreImpl {

    public Consumer<String> save(FixtureModel model) {
        return model::setName;
    }
}
