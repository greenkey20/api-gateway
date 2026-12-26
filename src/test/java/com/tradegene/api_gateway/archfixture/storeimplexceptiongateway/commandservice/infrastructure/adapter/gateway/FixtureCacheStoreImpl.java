package com.tradegene.api_gateway.archfixture.storeimplexceptiongateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.archfixture.storeimplexceptiongateway.exception.DomainException;

/** 규칙 자체 테스트용 위반 고정 클래스: 메모리 목록을 바꾸면서 DomainException을 던지는 StoreImpl. */
public class FixtureCacheStoreImpl {

    public void replace(String name) {
        if (name == null) {
            throw new DomainException();
        }
    }
}
