package com.tradegene.api_gateway.archfixture.compliant.commandservice.domain.model;

import com.tradegene.api_gateway.archfixture.compliant.base.BaseEntity;
import org.springframework.data.relational.core.mapping.Table;

/** 규칙 자체 테스트용 준수 고정 클래스: BaseEntity를 상속한 엔티티. abstract는 테스트 컨텍스트가 엔티티로 등록하지 않게 하기 위함. */
@Table(schema = "fixture", name = "fixtures")
public abstract class FixtureModel extends BaseEntity {

    private String name;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
