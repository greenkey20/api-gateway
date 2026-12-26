package com.tradegene.api_gateway.archfixture.recordnested.commandservice.infrastructure.adapter.gateway;

/** 규칙 자체 테스트용 위반 고정 클래스: 클래스 안쪽의 record. */
public class ViolatingFilter {

    private record RequestLog(String path) {
    }

    public String path() {
        return new RequestLog("/").path();
    }
}
