package com.tradegene.api_gateway.commandservice.infrastructure.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseOutput;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.UserLoginRequest;

import reactor.core.publisher.Mono;

/** 로그인 API가 UseCase에 넘기는 접속 IP: 실제 접속 주소가 IPv4일 때만 넘김 (스프링 컨텍스트 없음). */
class UserControllerTest {

    private static String loginIpAddress(InetSocketAddress remoteAddress) {
        AtomicReference<UserLoginUseCaseInput> captured = new AtomicReference<>();
        UserController controller = new UserController(input -> {
            captured.set(input);
            UserLoginUseCaseOutput output = new UserLoginUseCaseOutput();
            output.setUserId(42L);
            return Mono.just(output);
        });
        MockServerHttpRequest httpRequest = MockServerHttpRequest.post("/api/user/login")
                .header("X-Forwarded-For", "203.0.113.9")
                .remoteAddress(remoteAddress)
                .build();

        controller.login(new UserLoginRequest(), MockServerWebExchange.from(httpRequest)).block();
        return captured.get().getLoginIpAddress();
    }

    @Test
    @DisplayName("IPv4 접속 주소는 그대로 넘김")
    void IPv4() throws UnknownHostException {
        InetAddress address = InetAddress.getByAddress(new byte[]{(byte) 192, 0, 2, 7});

        assertThat(loginIpAddress(new InetSocketAddress(address, 1234))).isEqualTo("192.0.2.7");
    }

    @Test
    @DisplayName("IPv6이거나 풀리지 않은 이름이거나 주소가 없으면 넘기지 않음 (X-Forwarded-For로 대신하지 않음)")
    void IPv4가_아니면_없음() throws UnknownHostException {
        byte[] ipv6 = new byte[16];
        ipv6[15] = 1;

        assertThat(loginIpAddress(new InetSocketAddress(InetAddress.getByAddress(ipv6), 1234))).isNull();
        assertThat(loginIpAddress(InetSocketAddress.createUnresolved("client.test", 1234))).isNull();
        assertThat(loginIpAddress(null)).isNull();
    }
}
