package com.tradegene.api_gateway.archfixture.domainexceptionctor.exception;

/** 규칙 자체 테스트용 위반 고정 클래스: 생성자가 (ErrorInfo)·(ErrorInfo, String) 2개뿐임. */
public class DomainException extends RuntimeException {

    private final ErrorInfo errorInfo;

    public DomainException(ErrorInfo errorInfo) {
        this.errorInfo = errorInfo;
    }

    public DomainException(ErrorInfo errorInfo, String errorMessage) {
        super(errorMessage);
        this.errorInfo = errorInfo;
    }
}
