package com.tradegene.api_gateway.commandservice.application.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;
import lombok.ToString;

/** common 로그인 결과. common은 토큰을 본문이 아니라 쿠키로 주므로 쿠키 값을 담음. */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CommonLoginResponse {

    @ToString.Exclude
    private String token;  // common 토큰 (test_token 쿠키 값, 로그·toString에 남기지 않음)
}
