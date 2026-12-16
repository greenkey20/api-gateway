package com.tradegene.api_gateway.archfixture.fieldautowired.commandservice.application.service;

import org.springframework.beans.factory.annotation.Autowired;

/** 규칙 자체 테스트용 위반 고정 클래스: @Autowired 필드 주입 (스테레오타입 애노테이션 없음). */
public class ViolatingService {
    @Autowired
    private Object dependency;
}
