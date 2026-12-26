package com.tradegene.api_gateway.archfixture.beanutils.commandservice.application.service;

import org.springframework.beans.BeanUtils;

/** 규칙 자체 테스트용 위반 고정 클래스: MapperUtil이 아닌 곳에서 부르는 BeanUtils (스테레오타입 애노테이션 없음). */
public class ViolatingService {

    public void copy(Object source, Object target) {
        BeanUtils.copyProperties(source, target);
    }
}
