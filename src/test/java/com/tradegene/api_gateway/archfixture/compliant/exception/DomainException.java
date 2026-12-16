package com.tradegene.api_gateway.archfixture.compliant.exception;

/** 규칙 자체 테스트용 준수 고정 클래스: starter DomainException과 같은 모양의 업무 예외. */
public class DomainException extends RuntimeException {

    private final ErrorInfo errorInfo;

    public DomainException() {
        super();
        this.errorInfo = ErrorInfo.ERROR_9999;
    }

    public DomainException(Throwable cause) {
        super(cause.getMessage());
        this.errorInfo = ErrorInfo.ERROR_9999;
    }

    public DomainException(ErrorInfo errorInfo) {
        super(errorInfo.getMessage());
        this.errorInfo = errorInfo;
    }

    public DomainException(ErrorInfo errorInfo, String errorMessage) {
        super(errorInfo.getMessage() + " - " + errorMessage);
        this.errorInfo = errorInfo;
    }

    public ErrorInfo getErrorInfo() {
        return errorInfo;
    }
}
