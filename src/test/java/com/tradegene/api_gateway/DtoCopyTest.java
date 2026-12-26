package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.service.AuthenticationService;
import com.tradegene.api_gateway.commandservice.application.service.UserService;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.service.UserDomainService;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.UserLoginRequest;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.web.UserController;

/**
 * MapperUtil로 옮기는 곳마다 받는 쪽의 모든 칸이 채워지는지 봄. 칸 이름이나 형이 달라지면 오류 없이 비기 때문임.
 * 라우트(RouteDomainService)는 RouteDomainServiceTest가 값을 하나씩 봄.
 */
class DtoCopyTest {

    private static final ServerHttpRequest HTTP_REQUEST = MockServerHttpRequest.post("/api/user/login").build();

    static Stream<Arguments> copies() {
        UserController controller = new UserController(null);
        UserService userService = new UserService(null);
        AuthenticationService authenticationService = new AuthenticationService(null);
        UserDomainService userDomainService = new UserDomainService(null, null, null);
        return Stream.of(
                // loginIpAddress는 접속 주소, tokenType은 정해 둔 값으로 따로 채움
                Arguments.of(controller, "_setLoginUseCaseInput", new Object[]{filled(new UserLoginRequest()), HTTP_REQUEST}, "loginIpAddress"),
                Arguments.of(controller, "_setLoginResponse", new Object[]{filled(new UserLoginUseCaseOutput())}, "tokenType"),
                Arguments.of(userService, "_setLoginDomainServiceInput", new Object[]{filled(new UserLoginUseCaseInput())}, ""),
                Arguments.of(userService, "_setLoginUseCaseOutput", new Object[]{filled(new UserLoginDomainServiceOutput())}, ""),
                Arguments.of(authenticationService, "_setVerifyDomainServiceInput",
                        new Object[]{filled(new AuthenticationVerifyUseCaseInput())}, ""),
                Arguments.of(authenticationService, "_setVerifyUseCaseOutput",
                        new Object[]{filled(new AuthenticationVerifyDomainServiceOutput())}, ""),
                Arguments.of(userDomainService, "_setIssueDomainServiceInput",
                        new Object[]{filled(new AuthenticationVerifyDomainServiceOutput())}, ""));
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("받는 쪽의 모든 칸이 원본의 같은 이름 칸과 같음")
    @MethodSource("copies")
    void 모든_칸이_채워짐(Object owner, String method, Object[] args, String filledSeparately) {
        Object target = ReflectionTestUtils.invokeMethod(owner, method, args);

        Map<String, Object> copied = values(target);
        copied.remove(filledSeparately);
        Map<String, Object> source = values(args[0]);
        assertThat(copied).isNotEmpty().doesNotContainValue(null)
                .allSatisfy((name, value) -> assertThat(source).containsEntry(name, value));
    }

    /** 모든 칸에 서로 다른 값을 넣음. */
    private static Object filled(Object dto) {
        long number = 1;
        for (Field field : dto.getClass().getDeclaredFields()) {
            Object value = field.getType() == Long.class ? (Object) number++ : field.getName();
            ReflectionTestUtils.setField(dto, field.getName(), value);
        }
        return dto;
    }

    private static Map<String, Object> values(Object dto) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Field field : dto.getClass().getDeclaredFields()) {
            values.put(field.getName(), ReflectionTestUtils.getField(dto, field.getName()));
        }
        return values;
    }
}
