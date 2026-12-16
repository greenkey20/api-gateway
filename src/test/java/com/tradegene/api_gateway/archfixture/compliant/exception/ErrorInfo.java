package com.tradegene.api_gateway.archfixture.compliant.exception;

import org.springframework.http.HttpStatus;

/** 규칙 자체 테스트용 준수 고정 클래스: starter ErrorInfo와 같은 모양의 오류 코드 enum. */
public enum ErrorInfo {

    ERROR_0001("0001", "고정 문구", HttpStatus.BAD_REQUEST),
    ERROR_9999("9999", "고정 문구", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    ErrorInfo(String code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public static ErrorInfo valueOfCode(String code) {
        return null;
    }
}
