package com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out;

import com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.model.FixtureModel;

/** 규칙 자체 테스트용 준수 고정 클래스: 엔티티 하나만 받는 save와 다른 포트 메서드. */
public interface FixtureStore {

    void save(FixtureModel model);

    Runnable delete(FixtureModel model);
}
