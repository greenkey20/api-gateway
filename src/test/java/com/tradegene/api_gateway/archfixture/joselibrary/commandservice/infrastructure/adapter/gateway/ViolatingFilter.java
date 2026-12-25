package com.tradegene.api_gateway.archfixture.joselibrary.commandservice.infrastructure.adapter.gateway;

import com.nimbusds.jose.JWEDecrypter;

/** 규칙 자체 테스트용 위반 고정 클래스: 정한 곳 밖에서 쓰는 nimbus-jose-jwt. */
public class ViolatingFilter {
    private JWEDecrypter decrypter;
}
