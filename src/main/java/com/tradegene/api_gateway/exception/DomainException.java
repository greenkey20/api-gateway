package com.tradegene.api_gateway.exception;

import lombok.Getter;

/**
 * 게이트웨이 업무 예외 (starter DomainException과 같은 모양, starter 의존 없음).
 * 예외 문구(getMessage)가 응답 content.extraMessage로 나가므로 추가 문구에 내부 예외 문구·토큰·요청 본문을 넣지 않음.
 */
@Getter
public class DomainException extends RuntimeException {

    private final ErrorInfo errorInfo;

    public DomainException() {
        super();
        this.errorInfo = ErrorInfo.ERROR_9999;
    }

    public DomainException(Throwable cause) {
        super(cause.getMessage());
        if (cause instanceof DomainException) {
            this.errorInfo = ((DomainException) cause).getErrorInfo();
        } else {
            this.errorInfo = ErrorInfo.ERROR_9999;
        }
    }

    public DomainException(ErrorInfo errorInfo) {
        super(errorInfo.getMessage());
        this.errorInfo = errorInfo;
    }

    public DomainException(ErrorInfo errorInfo, String errorMessage) {
        super(errorInfo.getMessage() + " - " + errorMessage);
        this.errorInfo = errorInfo;
    }

}
