package com.tradegene.api_gateway.web;

/**
 * 요청 1건에 딸린 값의 이름. 필터·컨트롤러·전역 예외 처리기가 요청 속성(exchange attribute)으로 주고받음.
 * 토큰·비밀번호·요청 본문은 넣지 않음 (접근 로그에 나가는 값임).
 */
public final class RequestAttributes {

    // 추적 ID (String). Reactor Context에도 같은 이름으로 넣음
    public static final String TRACE_ID = RequestAttributes.class.getName() + ".traceId";

    // 인증을 통과했거나 로그인에 성공한 사용자 ID (Long)
    public static final String USER_ID = RequestAttributes.class.getName() + ".userId";

    // 게이트웨이가 만든 오류 응답의 코드 (String)
    public static final String ERROR_CODE = RequestAttributes.class.getName() + ".errorCode";

    // 거절 사유 코드 (String). 응답에는 넣지 않음
    public static final String FAILURE_REASON = RequestAttributes.class.getName() + ".failureReason";

    // 응답을 보내기 전에 클라이언트가 먼저 끊어 난 오류인지 (Boolean, 맞을 때만 넣음). 게이트웨이 고장과 구분해 로그를 남기는 데 씀
    public static final String CLIENT_DISCONNECTED = RequestAttributes.class.getName() + ".clientDisconnected";

    // 추적 ID를 주고받는 HTTP 헤더 이름 (기존 MSA와의 약속)
    public static final String TRACE_ID_HEADER = "trace_id";

    // 로그 한 줄의 [traceId] 칸을 채우는 MDC 이름 (logback-spring.xml)
    public static final String TRACE_ID_MDC_KEY = "traceId";

    private RequestAttributes() {
    }
}
