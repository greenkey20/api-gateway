package com.tradegene.api_gateway.commandservice.domain.code;

/**
 * 라우트 목록을 어디서 가져오는지 (gateway.route.source). 한 번에 한 곳만 씀: 둘을 합치면 DB에서 취소한 라우트가 설정 파일 쪽으로 계속 열림.
 * 정한 세 값만 있을 수 있게 하려고 String 상수(Code)가 아닌 enum으로 둠 (TokenSourceCode와 같음).
 */
public enum RouteSourceCode {

    PROPERTIES,     // 설정 파일의 라우트. DB를 읽지 않음
    COMPARE,        // 요청은 설정 파일의 라우트로 처리하고, DB 목록은 읽어서 비교만 함 (DB로 옮긴 뒤 지울 값)
    DATABASE        // tagw.apis의 활성 행
}
