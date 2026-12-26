package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseOutput;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.exception.FailureReasonException;

import reactor.core.publisher.Mono;

/** 검증을 통과한 신원에 빠진 값이 있으면 하위 서비스로 넘기지 않음 (스프링 컨텍스트 없음). */
class JwtAuthenticationFilterTest {

    /** 하위로 넘긴 요청의 헤더. 넘기지 않았으면 null. */
    private final AtomicReference<HttpHeaders> forwarded = new AtomicReference<>();

    private void filter(Long userId, String employeeNumber) {
        AuthenticationVerifyUseCaseOutput output = new AuthenticationVerifyUseCaseOutput();
        output.setUserId(userId);
        output.setEmployeeNumber(employeeNumber);
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(input -> Mono.just(output), new WebSessionCookieResolver());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/app/rule/api/x").header(HttpHeaders.AUTHORIZATION, "Bearer test"));

        filter.filter(exchange, next -> {
            forwarded.set(next.getRequest().getHeaders());
            return Mono.empty();
        }).block();
    }

    static Stream<Arguments> incomplete() {
        return Stream.of(
                Arguments.of("사용자 ID 없음", null, "E12345", "CLAIM_INVALID"),
                Arguments.of("로그인 아이디 없음", 42L, null, "EMPLOYEE_NUMBER_MISSING"),
                Arguments.of("둘 다 없음", null, null, "EMPLOYEE_NUMBER_MISSING"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("사용자 ID나 로그인 아이디가 없으면 1001로 거절하고 넘기지 않음")
    @MethodSource("incomplete")
    void 빠진_신원은_거절(String name, Long userId, String employeeNumber, String reason) {
        assertThatThrownBy(() -> filter(userId, employeeNumber))
                .isInstanceOfSatisfying(DomainException.class, e -> {
                    assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_1001);
                    assertThat(FailureReasonException.reasonOf(e)).isEqualTo(reason);
                });
        assertThat(forwarded).hasValue(null);
    }

    @Test
    @DisplayName("둘 다 있으면 신원 헤더로 넘김")
    void 신원_헤더() {
        filter(42L, "E12345");

        assertThat(forwarded.get().get("user_id")).containsExactly("42");
        assertThat(forwarded.get().get("employee_number")).containsExactly("E12345");
    }
}
