package com.tradegene.api_gateway.archfixture.transactionaladapter.commandservice.infrastructure.adapter.web;

import org.springframework.transaction.annotation.Transactional;

/** 규칙 자체 테스트용 위반 고정 클래스: 어댑터 클래스의 @Transactional. */
@Transactional
public abstract class ViolatingController {
}
