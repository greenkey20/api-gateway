package com.tradegene.api_gateway.utils;

/** 공통 함수 (starter CommonUtil과 같은 이름과 동작, starter 의존 없음). 쓰는 메서드만 둠. */
public class CommonUtil {

    public static boolean isNullOrBlank(String obj) {
        return obj == null || obj.isBlank();
    }

    public static boolean isNullOrZero(Long obj) {
        return obj == null || obj == 0;
    }
}
