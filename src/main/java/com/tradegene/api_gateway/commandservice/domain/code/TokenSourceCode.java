package com.tradegene.api_gateway.commandservice.domain.code;

/**
 * 검증할 토큰을 어디서 꺼냈는지 (자격 증명 출처, ADR-011). 출처가 발급처 검증 규칙을 정함.
 * 기준 모듈의 domain/code는 String 상수 클래스(Code)지만, 출처는 switch로 빠짐없이 나눠야 해서 enum으로 둠 (승인된 계획).
 */
public enum TokenSourceCode {

    COMMON,     // test_token 쿠키 → common 규칙 (HS512)
    AUTH,       // jwt_token 쿠키 → auth 규칙 (HS256·iss)
    GATEWAY,    // 게이트웨이가 발행한 토큰 → 게이트웨이 규칙 (HS384·iss). 쿠키로는 받지 않고 Bearer에서만 고름
    SESSION,    // 웹 세션 쿠키(NextAuth) → 세션 규칙 (JWE, dir·A256GCM)
    BEARER      // Authorization Bearer → 토큰 헤더 alg로 common·auth·게이트웨이 규칙 중 하나를 고름
}
