package com.tradegene.api_gateway.archfixture.domainserviceservice.commandservice.domain.service;

import org.springframework.stereotype.Service;

/** 규칙 자체 테스트용 위반 고정 클래스: @Component가 아니라 @Service를 붙인 도메인 서비스. abstract는 테스트 컨텍스트가 빈으로 등록하지 않게 하기 위함. */
@Service
public abstract class FixtureDomainService {
}
