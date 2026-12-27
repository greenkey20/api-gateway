package com.tradegene.api_gateway.archfixture.otherport.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.archfixture.otherport.commandservice.application.ports.out.FixtureReader;
import com.tradegene.api_gateway.archfixture.otherport.commandservice.application.ports.out.FixtureStore;

/** 규칙 자체 테스트용 위반 고정 클래스: Store를 구현하면서 자기 포트가 아닌 Reader도 쓰는 클래스. */
public abstract class ViolatingStoreImpl implements FixtureStore {
    abstract void use(FixtureReader port);
}
