package com.tradegene.api_gateway.archfixture.storeimplhelper.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplhelper.commandservice.application.ports.out.FixtureStore;

/** 규칙 자체 테스트용 위반 고정 클래스: 이름이 _로 시작하지 않는 private 보조 메서드가 있는 StoreImpl. */
public class FixtureStoreImpl implements FixtureStore {

    @Override
    public void save(String name) {
        normalize(name);
    }

    private String normalize(String name) {
        return name.trim();
    }
}
