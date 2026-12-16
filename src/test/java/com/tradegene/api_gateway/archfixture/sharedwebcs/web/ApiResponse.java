package com.tradegene.api_gateway.archfixture.sharedwebcs.web;

import com.tradegene.api_gateway.archfixture.sharedwebcs.commandservice.infrastructure.config.FixtureConfig;

/** 규칙 자체 테스트용 위반 고정 클래스: web → commandservice 의존. */
public class ApiResponse {

    private final FixtureConfig config = new FixtureConfig();
}
