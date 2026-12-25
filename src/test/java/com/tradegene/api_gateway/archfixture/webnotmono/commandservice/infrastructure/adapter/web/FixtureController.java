package com.tradegene.api_gateway.archfixture.webnotmono.commandservice.infrastructure.adapter.web;

import org.springframework.web.bind.annotation.PostMapping;

/** 규칙 자체 테스트용 위반 고정 클래스: Mono를 돌려주지 않는 요청 처리 메서드. */
public class FixtureController {

    @PostMapping("/fixture")
    public String register() {
        return "";
    }
}
