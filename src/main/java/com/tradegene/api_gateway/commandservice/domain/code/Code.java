package com.tradegene.api_gateway.commandservice.domain.code;

/** DB에 저장하는 코드 값 (기존 서비스의 Code와 같은 모양). */
public final class Code {

    // 여부 (cancel_yn 등)
    public static final String YES = "Y";
    public static final String NO = "N";

    // HTTP 메서드 (http_method). 표준 메서드 이름 말고 따로 정한 값
    public static final String HTTP_METHOD_ALL = "ALL"; // 모든 메서드 (서비스 단위 라우트)
}
