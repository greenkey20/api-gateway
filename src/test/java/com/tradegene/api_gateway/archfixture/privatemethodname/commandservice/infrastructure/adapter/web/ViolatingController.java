package com.tradegene.api_gateway.archfixture.privatemethodname.commandservice.infrastructure.adapter.web;

/** 규칙 자체 테스트용 위반 고정 클래스: _로 시작하지 않는 private 메서드. */
public class ViolatingController {

    public String detail() {
        return value();
    }

    private String value() {
        return "";
    }
}
