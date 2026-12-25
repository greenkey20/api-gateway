package com.tradegene.api_gateway.archfixture.compliant.commandservice.infrastructure.adapter.web;

import org.springframework.web.bind.annotation.PostMapping;
import reactor.core.publisher.Mono;

/** 규칙 자체 테스트용 준수 고정 클래스: web 어댑터 → ports.in (허용), 필드는 private final + 생성자. */
public class FixtureController {
    private final com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.in.FixtureUseCase useCase;

    public FixtureController(com.tradegene.api_gateway.archfixture.compliant.commandservice.application.ports.in.FixtureUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/fixture")
    public Mono<String> register() {
        return Mono.just("");
    }

    private String helper() {
        return "";
    }
}
