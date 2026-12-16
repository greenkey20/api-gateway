package com.tradegene.api_gateway.archfixture.compliant.commandservice.application.dto;

/** 규칙 자체 테스트용 준수 고정 클래스: application.dto (최상위는 일반 클래스, 안에 둔 중첩 record는 허용). */
public class FixtureUseCaseInput {

    public record Item(String name) {
    }
}
