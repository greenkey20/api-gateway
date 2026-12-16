package com.tradegene.api_gateway.archfixture.stdout.commandservice.infrastructure.config;

/** 규칙 자체 테스트용 위반 고정 클래스: System.out 사용. */
public class ViolatingConfig {
    void print() {
        System.out.println("fixture");
    }
}
