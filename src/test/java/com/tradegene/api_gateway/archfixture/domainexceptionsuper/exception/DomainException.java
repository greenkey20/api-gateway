package com.tradegene.api_gateway.archfixture.domainexceptionsuper.exception;

/** 규칙 자체 테스트용 위반 고정 클래스: RuntimeException이 아니라 Exception을 상속함. */
public class DomainException extends Exception {

    private final ErrorInfo errorInfo;

    public DomainException() {
        this.errorInfo = ErrorInfo.ERROR_9999;
    }

    public DomainException(Throwable cause) {
        super(cause.getMessage());
        this.errorInfo = ErrorInfo.ERROR_9999;
    }

    public DomainException(ErrorInfo errorInfo) {
        this.errorInfo = errorInfo;
    }

    public DomainException(ErrorInfo errorInfo, String errorMessage) {
        super(errorMessage);
        this.errorInfo = errorInfo;
    }
}
