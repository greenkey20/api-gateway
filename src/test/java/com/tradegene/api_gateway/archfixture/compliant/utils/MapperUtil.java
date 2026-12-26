package com.tradegene.api_gateway.archfixture.compliant.utils;

import org.springframework.beans.BeanUtils;

/** 규칙 자체 테스트용 준수 고정 클래스: 값 복사. */
public class MapperUtil {

    public static void copyProperties(Object source, Object target) {
        BeanUtils.copyProperties(source, target);
    }
}
