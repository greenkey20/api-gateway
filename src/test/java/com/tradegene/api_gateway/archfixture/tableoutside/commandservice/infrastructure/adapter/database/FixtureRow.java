package com.tradegene.api_gateway.archfixture.tableoutside.commandservice.infrastructure.adapter.database;

import org.springframework.data.relational.core.mapping.Table;

/** 규칙 자체 테스트용 위반 고정 클래스: domain.model 밖에 둔 @Table 클래스. abstract는 테스트 컨텍스트가 엔티티로 등록하지 않게 하기 위함. */
@Table(schema = "fixture", name = "fixtures")
public abstract class FixtureRow {
}
