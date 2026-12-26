package com.tradegene.api_gateway.exception;

/**
 * 거절 사유 코드를 DomainException의 원인(cause)으로 넘기는 예외. 사유는 접근 로그에만 쓰고 응답에는 넣지 않음.
 * 문구는 게이트웨이가 정한 사유 코드뿐임 (라이브러리 예외·토큰·클레임을 담지 않음). 스택은 만들지 않음.
 */
public class FailureReasonException extends RuntimeException {

    public FailureReasonException(String reasonCode) {
        super(reasonCode, null, false, false);
    }

    /** ex의 원인에 담긴 사유 코드. 없으면 null. */
    public static String reasonOf(Throwable ex) {
        return ex.getCause() instanceof FailureReasonException ? ex.getCause().getMessage() : null;
    }
}
