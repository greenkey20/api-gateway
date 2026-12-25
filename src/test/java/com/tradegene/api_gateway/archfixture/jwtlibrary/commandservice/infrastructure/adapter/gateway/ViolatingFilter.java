package com.tradegene.api_gateway.archfixture.jwtlibrary.commandservice.infrastructure.adapter.gateway;

import io.jsonwebtoken.JwtParser;

/** 규칙 자체 테스트용 위반 고정 클래스: 정한 곳 밖에서 쓰는 jjwt. */
public class ViolatingFilter {
    private JwtParser parser;
}
