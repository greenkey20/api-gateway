package com.tradegene.api_gateway.archfixture.storesavetype.commandservice.application.ports.out;

/** 규칙 자체 테스트용 위반 고정 클래스: 엔티티가 아닌 값을 받는 save. */
public interface FixtureStore {

    void save(String model);
}
