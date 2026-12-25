package com.tradegene.api_gateway.archfixture.storeimplextramethod.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.storeimplextramethod.commandservice.application.ports.out.FixtureStore;

/** 규칙 자체 테스트용 위반 고정 클래스: 포트에 없는 public 메서드가 있는 StoreImpl (이름은 포트의 save와 같고 인자가 다름). */
public class FixtureStoreImpl implements FixtureStore {

    @Override
    public void save(String name) {
    }

    public void save(String name, String employeeNumber) {
    }
}
