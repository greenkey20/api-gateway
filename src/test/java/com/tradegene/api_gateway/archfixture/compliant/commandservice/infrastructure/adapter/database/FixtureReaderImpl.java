package com.tradegene.api_gateway.archfixture.compliant.commandservice.infrastructure.adapter.database;

/** 규칙 자체 테스트용 준수 고정 클래스: database 어댑터 → ports.out (허용), 필드는 private final + 생성자. */
public class FixtureReaderImpl
        implements com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureReader {
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureReader reader;

    public FixtureReaderImpl(com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.out.FixtureReader reader) {
        this.reader = reader;
    }
}
