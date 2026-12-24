package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.application.dto.CommonLoginResponse;
import reactor.core.publisher.Mono;

/** common 서비스 호출. */
public interface CommonClient {

    /**
     * common 로그인. 한 번만 부르고 다시 시도하지 않음 (common은 비밀번호가 5번 틀리면 계정을 잠금).
     * 실패는 DomainException 오류 신호: 1001 common이 로그인을 거절함, 1005 연결 실패·그 밖의 응답, 1006 시간 초과.
     *
     * @param loginIpAddress 접속 IPv4 주소. null이면 보내지 않음
     */
    Mono<CommonLoginResponse> login(String userDefinedField, String password, String loginIpAddress);
}
