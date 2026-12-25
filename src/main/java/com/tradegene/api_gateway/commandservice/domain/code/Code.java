package com.tradegene.api_gateway.commandservice.domain.code;

/** DB와 토큰에 쓰는 코드 값 (기존 서비스의 Code와 같은 모양). */
public final class Code {

    // 여부 (cancel_yn 등)
    public static final String YES = "Y";
    public static final String NO = "N";

    // HTTP 메서드 (http_method). 표준 메서드 이름 말고 따로 정한 값
    public static final String HTTP_METHOD_ALL = "ALL"; // 모든 메서드 (서비스 단위 라우트)

    // 게이트웨이 토큰의 발급자 (iss). 발급(GatewayTokenDomainService)과 확인(JwtConfig gatewayJwtParser)이 같은 값을 씀
    public static final String GATEWAY_TOKEN_ISSUER = "api-gateway";
}
