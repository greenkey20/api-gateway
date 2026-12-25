package com.tradegene.api_gateway.archfixture.servicecomponent.commandservice.application.service;

import org.springframework.stereotype.Component;

/** 규칙 자체 테스트용 위반 고정 클래스: @Service가 아니라 @Component를 붙인 UseCase 구현체. abstract는 테스트 컨텍스트가 빈으로 등록하지 않게 하기 위함. */
@Component
public abstract class FixtureService {
}
