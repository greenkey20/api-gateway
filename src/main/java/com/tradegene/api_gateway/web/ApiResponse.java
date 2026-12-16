package com.tradegene.api_gateway.web;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * 기존 MSA 공통 응답 형식(ApiResponse) {"status":"success"|"error","content":…} (starter ApiResponse와 같은 모양).
 */
@Getter
@ToString
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApiResponse<T> {
    private static final String SUCCESS = "success";
    private static final String ERROR = "error";

    private String status;
    private T content;

    private ApiResponse(String status, T content) {
        this.status = status;
        this.content = content;
    }

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(SUCCESS, data);
    }

    public static <T> ApiResponse<T> error(T data) {
        return new ApiResponse<>(ERROR, data);
    }
}
