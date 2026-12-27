package com.tradegene.api_gateway.commandservice.domain.code;

/** 정해 둔 코드 값 (기존 서비스의 Code와 같은 모양). */
public final class Code {

    // 여부 (cancel_yn 등)
    public static final String YES = "Y";
    public static final String NO = "N";

    // HTTP 메서드 (http_method). 표준 메서드 이름 말고 따로 정한 값
    public static final String HTTP_METHOD_ALL = "ALL"; // 모든 메서드 (서비스 단위 라우트)

    // tagw.apis의 칸 길이
    public static final int API_NAME_MAX_LENGTH = 200;
    public static final int REQUEST_PATH_MAX_LENGTH = 255;

    // 게이트웨이 토큰의 발급자 (iss). 발급(GatewayTokenDomainService)과 확인(JwtConfig gatewayJwtParser)이 같은 값을 씀
    public static final String GATEWAY_TOKEN_ISSUER = "api-gateway";

    // 라우트 원천 (gateway.route.source). 한 번에 한 곳만 씀: 둘을 합치면 DB에서 취소한 라우트가 설정 파일 쪽으로 계속 열림
    public static final String ROUTE_SOURCE_PROPERTIES = "properties"; // 설정 파일의 라우트. DB를 읽지 않음
    public static final String ROUTE_SOURCE_COMPARE = "compare"; // 요청은 설정 파일의 라우트로 처리하고, DB 목록은 읽어서 비교만 함 (DB로 옮긴 뒤 지울 값)
    public static final String ROUTE_SOURCE_DATABASE = "database"; // tagw.apis의 활성 행

    // 토큰 출처: 검증할 토큰을 어디서 꺼냈는지 (ADR-011). 출처가 발급처 검증 규칙을 정함
    public static final String TOKEN_SOURCE_COMMON = "COMMON"; // test_token 쿠키 → common 규칙 (HS512)
    public static final String TOKEN_SOURCE_AUTH = "AUTH"; // jwt_token 쿠키 → auth 규칙 (HS256·iss)
    public static final String TOKEN_SOURCE_GATEWAY = "GATEWAY"; // 게이트웨이가 발행한 토큰 → 게이트웨이 규칙 (HS384·iss). 쿠키로는 받지 않고 Bearer에서만 고름
    public static final String TOKEN_SOURCE_SESSION = "SESSION"; // 웹 세션 쿠키(NextAuth) → 세션 규칙 (JWE, dir·A256GCM)
    public static final String TOKEN_SOURCE_BEARER = "BEARER"; // Authorization Bearer → 토큰 헤더 alg로 common·auth·게이트웨이 규칙 중 하나를 고름

    // 인증 실패(1001)와 1002(화면 주소 거절, 관리 API에 common Bearer가 아닌 자격 증명) 사유. 접근 로그에만 남기고 응답은 사유와 관계없이 같음
    public static final String AUTHENTICATION_FAILURE_TOKEN_MISSING = "TOKEN_MISSING"; // 토큰이 없거나 빈 값
    public static final String AUTHENTICATION_FAILURE_CREDENTIAL_DUPLICATED = "CREDENTIAL_DUPLICATED"; // Authorization이나 토큰 쿠키가 둘 이상, 세션 쿠키가 겹침
    public static final String AUTHENTICATION_FAILURE_AUTHORIZATION_INVALID = "AUTHORIZATION_INVALID"; // Authorization이 "Bearer 토큰" 모양이 아님
    public static final String AUTHENTICATION_FAILURE_TOKEN_MALFORMED = "TOKEN_MALFORMED"; // 토큰을 읽을 수 없음 (형식·인코딩·압축), 세션 쿠키의 이름이나 조각이 틀림
    public static final String AUTHENTICATION_FAILURE_ALGORITHM_NOT_ALLOWED = "ALGORITHM_NOT_ALLOWED"; // 허용하지 않는 서명·암호 알고리즘이거나 서명 없음
    public static final String AUTHENTICATION_FAILURE_SIGNATURE_INVALID = "SIGNATURE_INVALID"; // 서명 불일치, 세션 쿠키 해독 실패 (다른 키·변조)
    public static final String AUTHENTICATION_FAILURE_TOKEN_EXPIRED = "TOKEN_EXPIRED"; // 만료
    public static final String AUTHENTICATION_FAILURE_ISSUER_INVALID = "ISSUER_INVALID"; // 발급자(iss)가 규칙과 다름
    public static final String AUTHENTICATION_FAILURE_CLAIM_INVALID = "CLAIM_INVALID"; // 만료 시각·로그인 아이디·사용자 ID 클레임이 없거나 모양이 다름, 사용 시작 시각(nbf) 전
    public static final String AUTHENTICATION_FAILURE_EMPLOYEE_NUMBER_MISSING = "EMPLOYEE_NUMBER_MISSING"; // 검증은 통과했으나 로그인 아이디를 알 수 없음 (auth 토큰)
    public static final String AUTHENTICATION_FAILURE_ORIGIN_MISSING = "ORIGIN_MISSING"; // 세션 쿠키로 온 변경 요청·웹소켓인데 화면 주소(Origin)가 없음 (1002)
    public static final String AUTHENTICATION_FAILURE_VERIFICATION_ERROR = "VERIFICATION_ERROR"; // 그 밖의 검증 실패
}
