package com.tradegene.api_gateway.archfixture.domaindtomodel.commandservice.domain.dto;

import com.tradegene.api_gateway.archfixture.domaindtomodel.commandservice.domain.model.FixtureModel;

import java.util.List;

/** 규칙 자체 테스트용 위반 고정 클래스: 엔티티를 목록의 제네릭 인자로만 담은 domain.dto. */
public class FixtureDomainServiceInput {
    private List<FixtureModel> grid;
}
