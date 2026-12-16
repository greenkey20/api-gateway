package com.tradegene.api_gateway.archfixture.sharedcs.exception;

import com.tradegene.api_gateway.archfixture.sharedcs.commandservice.infrastructure.config.FixtureConfig;

/** 규칙 자체 테스트용 위반 고정 클래스: exception → commandservice 의존. */
public class ViolatingErrorHandler {

    private final FixtureConfig config = new FixtureConfig();
}
