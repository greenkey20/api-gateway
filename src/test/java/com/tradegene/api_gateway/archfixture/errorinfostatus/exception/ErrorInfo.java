package com.tradegene.api_gateway.archfixture.errorinfostatus.exception;

/** 규칙 자체 테스트용 위반 고정 클래스: ErrorInfo의 HTTP 상태가 HttpStatus가 아닌 숫자. */
public enum ErrorInfo {

    ERROR_9999("9999", "고정 문구", 500);

    private final String code;
    private final String message;
    private final int httpStatus;

    ErrorInfo(String code, String message, int httpStatus) {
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

    public int getHttpStatus() {
        return httpStatus;
    }

    public static ErrorInfo valueOfCode(String code) {
        return null;
    }
}
