package com.tradegene.api_gateway.archfixture.compliant.exception;

import com.tradegene.api_gateway.archfixture.compliant.web.ApiResponse;

/** 규칙 자체 테스트용 준수 고정 클래스: exception → web 의존은 허용 (commandservice 의존 없음). */
public class FixtureErrorHandler {

    public ApiResponse<ErrorDto> handle(DomainException ex) {
        return ApiResponse.error(new ErrorDto());
    }
}
