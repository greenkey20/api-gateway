package com.tradegene.api_gateway.archfixture.applicationrunner.commandservice.infrastructure.adapter.gateway;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

/** 규칙 자체 테스트용 위반 고정 클래스: ApplicationRunner 구현. */
public class ViolatingRunner implements ApplicationRunner {

    @Override
    public void run(ApplicationArguments args) {
    }
}
