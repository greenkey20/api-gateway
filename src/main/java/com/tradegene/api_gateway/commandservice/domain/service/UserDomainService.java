package com.tradegene.api_gateway.commandservice.domain.service;

import com.tradegene.api_gateway.commandservice.application.dto.CommonLoginResponse;
import com.tradegene.api_gateway.commandservice.application.ports.out.CommonClient;
import com.tradegene.api_gateway.commandservice.domain.code.TokenSourceCode;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.GatewayTokenIssueDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.GatewayTokenIssueDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceOutput;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.utils.CommonUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * SDK 로그인 순서 (ADR-033): 필수값 확인 → common 로그인 → common 토큰 확인 → 게이트웨이 토큰 발행.
 * common 토큰은 사용자 ID·로그인 아이디를 얻는 데만 쓰고 버림. 확인되지 않으면 게이트웨이 토큰을 발행하지 않음.
 */
@Component
@RequiredArgsConstructor
public class UserDomainService {

    private final CommonClient commonClient;

    private final AuthenticationDomainService authenticationDomainService;

    private final GatewayTokenDomainService gatewayTokenDomainService;

    public Mono<UserLoginDomainServiceOutput> login(UserLoginDomainServiceInput input) {
        // 입력값 검증에서 던진 예외도 오류 신호가 되게 defer 안에서 부름
        return Mono.defer(() -> {
            /* =================================================================
             * 1. 입력값 검증
             * ================================================================= */
            _checkLoginInput(input);

            /* =================================================================
             * 4. 컴포넌트 호출 (common 로그인 → common 토큰 확인 → 게이트웨이 토큰 발행)
             * ================================================================= */
            return commonClient.login(input.getUserDefinedField(), input.getPassword(), input.getLoginIpAddress())
                    .map(this::_verifyCommonToken)
                    /* =================================================================
                     * 5. 출력값 조립
                     * ================================================================= */
                    .map(identity -> _setLoginDomainServiceOutput(identity,
                            gatewayTokenDomainService.issue(_setIssueDomainServiceInput(identity))));
        });
    }

    private void _checkLoginInput(UserLoginDomainServiceInput input) {
        // 로그인 아이디
        if (CommonUtil.isNullOrBlank(input.getUserDefinedField())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "아이디");
        }

        // 비밀번호
        if (CommonUtil.isNullOrBlank(input.getPassword())) {
            throw new DomainException(ErrorInfo.ERROR_0001, "비밀번호");
        }
    }

    // common이 로그인을 받아 준 뒤의 토큰 오류는 사용자의 인증 실패(1001)가 아니라 common 쪽 문제 → 1005
    private AuthenticationVerifyDomainServiceOutput _verifyCommonToken(CommonLoginResponse response) {
        AuthenticationVerifyDomainServiceInput verifyInput = new AuthenticationVerifyDomainServiceInput();
        verifyInput.setToken(response.getToken());
        verifyInput.setSource(TokenSourceCode.COMMON);
        try {
            return authenticationDomainService.verify(verifyInput);
        } catch (DomainException e) {
            throw new DomainException(ErrorInfo.ERROR_1005);
        }
    }

    private GatewayTokenIssueDomainServiceInput _setIssueDomainServiceInput(AuthenticationVerifyDomainServiceOutput identity) {
        GatewayTokenIssueDomainServiceInput issueInput = new GatewayTokenIssueDomainServiceInput();
        issueInput.setUserId(identity.getUserId());
        issueInput.setEmployeeNumber(identity.getEmployeeNumber());
        return issueInput;
    }

    private UserLoginDomainServiceOutput _setLoginDomainServiceOutput(AuthenticationVerifyDomainServiceOutput identity,
            GatewayTokenIssueDomainServiceOutput issueOutput) {
        UserLoginDomainServiceOutput output = new UserLoginDomainServiceOutput();
        output.setAccessToken(issueOutput.getToken());
        output.setExpiresIn(issueOutput.getExpiresIn());
        output.setUserId(identity.getUserId());
        return output;
    }
}
