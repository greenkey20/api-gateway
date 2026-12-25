package com.tradegene.api_gateway.archfixture.storesaveargs.commandservice.application.ports.out;

import com.tradegene.api_gateway.archfixture.storesaveargs.commandservice.domain.model.FixtureModel;

/** 규칙 자체 테스트용 위반 고정 클래스: 엔티티 말고도 인자를 받는 save. */
public interface FixtureStore {

    void save(FixtureModel model, String employeeNumber);
}
