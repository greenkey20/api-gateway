package com.tradegene.api_gateway.archfixture.compliant.web;

/** 규칙 자체 테스트용 준수 고정 클래스: commandservice에 의존하지 않는 공통 응답 형식. */
public class ApiResponse<T> {

    private final T content;

    private ApiResponse(T content) {
        this.content = content;
    }

    public static <T> ApiResponse<T> error(T data) {
        return new ApiResponse<>(data);
    }
}
