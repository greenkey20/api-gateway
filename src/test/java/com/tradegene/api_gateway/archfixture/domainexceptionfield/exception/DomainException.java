package com.tradegene.api_gateway.archfixture.domainexceptionfield.exception;

/** 규칙 자체 테스트용 위반 고정 클래스: errorInfo 말고 extraMessage 필드가 더 있음. */
public class DomainException extends RuntimeException {

    private final ErrorInfo errorInfo;
    private final String extraMessage;

    public DomainException() {
        this.errorInfo = ErrorInfo.ERROR_9999;
        this.extraMessage = null;
    }

    public DomainException(Throwable cause) {
        super(cause.getMessage());
        this.errorInfo = ErrorInfo.ERROR_9999;
        this.extraMessage = null;
    }

    public DomainException(ErrorInfo errorInfo) {
        this.errorInfo = errorInfo;
        this.extraMessage = null;
    }

    public DomainException(ErrorInfo errorInfo, String errorMessage) {
        this.errorInfo = errorInfo;
        this.extraMessage = errorMessage;
    }
}
