package com.tradegene.api_gateway.commandservice.infrastructure.adapter.web;

import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.ports.in.UserUseCase;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.UserLoginRequest;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.UserLoginResponse;
import com.tradegene.api_gateway.web.ApiResponse;
import com.tradegene.api_gateway.web.RequestAttributes;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.Inet4Address;
import java.net.InetSocketAddress;

/**
 * SDK 로그인 API (ADR-033). 토큰 없이 부를 수 있는 업무 API는 이것 하나임.
 * gateway.login.enabled=true일 때만 만들어짐 (꺼져 있으면 404).
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/user")
@ConditionalOnProperty(name = "gateway.login.enabled", havingValue = "true")
public class UserController {

    private static final String TOKEN_TYPE = "Bearer";

    private final UserUseCase userUseCase;

    @PostMapping("/login")
    public Mono<ResponseEntity<ApiResponse<UserLoginResponse>>> login(@RequestBody UserLoginRequest request,
            ServerWebExchange exchange) {
        /* =================================================================
         * UseCase 호출
         * ================================================================= */
        return userUseCase.login(_setLoginUseCaseInput(request, exchange.getRequest()))
                // 접근 로그의 userId 칸. 실패하면 입력한 사번도 남기지 않음
                .doOnNext(output -> exchange.getAttributes().put(RequestAttributes.USER_ID, output.getUserId()))
                /* =================================================================
                 * 출력값 조립 (토큰이 든 응답은 저장되지 않게 함)
                 * ================================================================= */
                .map(output -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(ApiResponse.success(_setLoginResponse(output))));
    }

    private UserLoginUseCaseInput _setLoginUseCaseInput(UserLoginRequest request, ServerHttpRequest httpRequest) {
        UserLoginUseCaseInput input = new UserLoginUseCaseInput();
        input.setUserDefinedField(request.getUserDefinedField());
        input.setPassword(request.getPassword());
        input.setLoginIpAddress(_remoteIpv4(httpRequest.getRemoteAddress()));
        return input;
    }

    // 실제 접속 주소만 씀 (X-Forwarded-For는 보지 않음, server.forward-headers-strategy=none).
    // IPv6이거나 주소를 모르면 null (common 이력의 IP 칸이 15자). 이름 풀이를 하는 메서드는 부르지 않음
    private String _remoteIpv4(InetSocketAddress remoteAddress) {
        if (remoteAddress != null && remoteAddress.getAddress() instanceof Inet4Address) {
            return remoteAddress.getAddress().getHostAddress();
        }
        return null;
    }

    private UserLoginResponse _setLoginResponse(UserLoginUseCaseOutput output) {
        UserLoginResponse response = new UserLoginResponse();
        response.setAccessToken(output.getAccessToken());
        response.setTokenType(TOKEN_TYPE);
        response.setExpiresIn(output.getExpiresIn());
        response.setUserId(output.getUserId());
        return response;
    }
}
