package com.tradegene.api_gateway.archfixture.codemethod.commandservice.domain.code;

/** 규칙 자체 테스트용 위반 고정 클래스: 메서드가 있는 상수 클래스. */
public class Code {
    public static final String YES = "Y";

    public static boolean isYes(String value) {
        return YES.equals(value);
    }
}
