package com.tradegene.api_gateway.archfixture.implreader.commandservice.infrastructure.adapter.database;

/** 규칙 자체 테스트용 위반 고정 클래스: 포트를 구현하지 않으면서 이름만 ReaderImpl인 클래스 → Reader. */
public abstract class ViolatingReaderImpl {
    abstract void use(com.tradegene.api_gateway.archfixture.implreader.commandservice.application.ports.out.FixtureReader port);
}
