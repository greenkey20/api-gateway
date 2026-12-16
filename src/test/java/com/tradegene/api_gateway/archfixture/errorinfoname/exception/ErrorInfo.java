package com.tradegene.api_gateway.archfixture.errorinfoname.exception;

import org.springframework.http.HttpStatus;

/** 규칙 자체 테스트용 위반 고정 클래스: ErrorInfo 상수 이름이 ERROR_숫자4자리가 아님. */
public enum ErrorInfo {

    SYSTEM_ERROR("9999", "고정 문구", HttpStatus.INTERNAL_SERVER_ERROR);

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
