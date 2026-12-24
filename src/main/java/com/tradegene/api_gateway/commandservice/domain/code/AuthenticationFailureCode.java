package com.tradegene.api_gateway.commandservice.domain.code;

/**
 * 인증 실패(1001)와 화면 주소 거절(1002) 사유. 접근 로그에만 남기고 응답은 사유와 관계없이 같음.
 */
public enum AuthenticationFailureCode {

    TOKEN_MISSING,              // 토큰이 없거나 빈 값
    CREDENTIAL_DUPLICATED,      // Authorization이나 토큰 쿠키가 둘 이상, 세션 쿠키가 겹침
    AUTHORIZATION_INVALID,      // Authorization이 "Bearer 토큰" 모양이 아님
    TOKEN_MALFORMED,            // 토큰을 읽을 수 없음 (형식·인코딩·압축), 세션 쿠키의 이름이나 조각이 틀림
    ALGORITHM_NOT_ALLOWED,      // 허용하지 않는 서명·암호 알고리즘이거나 서명 없음
    SIGNATURE_INVALID,          // 서명 불일치, 세션 쿠키 해독 실패(다른 키·변조)
    TOKEN_EXPIRED,              // 만료
    ISSUER_INVALID,             // 발급자(iss)가 규칙과 다름
    CLAIM_INVALID,              // 만료 시각·사번·사용자 ID 클레임이 없거나 모양이 다름, 사용 시작 시각(nbf) 전
    EMPLOYEE_NUMBER_MISSING,    // 검증은 통과했으나 사번을 알 수 없음 (auth 토큰)
    ORIGIN_MISSING,             // 세션 쿠키로 온 변경 요청·웹소켓인데 화면 주소(Origin)가 없음 (1002)
    VERIFICATION_ERROR          // 그 밖의 검증 실패
}
