package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.base.BaseEntity;
import com.tradegene.api_gateway.commandservice.application.dto.ApiCancelUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiCancelUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiModifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiModifyUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiRegisterUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiRegisterUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderOutput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.dto.AuthenticationVerifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.UserLoginUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.service.ApiService;
import com.tradegene.api_gateway.commandservice.application.service.AuthenticationService;
import com.tradegene.api_gateway.commandservice.application.service.UserService;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiCancelDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiModifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiModifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiRegisterDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiRegisterDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiScrollDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiScrollDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.AuthenticationVerifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.UserLoginDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.commandservice.domain.service.ApiDomainService;
import com.tradegene.api_gateway.commandservice.domain.service.UserDomainService;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.ApiCancelRequest;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.ApiModifyRequest;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.ApiRegisterRequest;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.ApiScrollRequest;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.UserLoginRequest;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.web.ApiController;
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
        ApiController apiController = new ApiController(null, null);
        ApiService apiService = new ApiService(null);
        ApiDomainService apiDomainService = new ApiDomainService(null, null, null, null);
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
                        new Object[]{filled(new AuthenticationVerifyDomainServiceOutput())}, ""),
                Arguments.of(apiController, "_setRegisterUseCaseInput", new Object[]{filled(new ApiRegisterRequest())}, ""),
                Arguments.of(apiController, "_setRegisterResponse", new Object[]{filled(new ApiRegisterUseCaseOutput())}, ""),
                Arguments.of(apiService, "_setRegisterDomainServiceInput", new Object[]{filled(new ApiRegisterUseCaseInput())}, ""),
                Arguments.of(apiService, "_setRegisterUseCaseOutput", new Object[]{filled(new ApiRegisterDomainServiceOutput())}, ""),
                Arguments.of(apiDomainService, "_setRegisterOutput", new Object[]{filled(new Api())}, ""),
                Arguments.of(apiController, "_setModifyUseCaseInput", new Object[]{filled(new ApiModifyRequest())}, ""),
                Arguments.of(apiController, "_setModifyResponse", new Object[]{filled(new ApiModifyUseCaseOutput())}, ""),
                Arguments.of(apiService, "_setModifyDomainServiceInput", new Object[]{filled(new ApiModifyUseCaseInput())}, ""),
                Arguments.of(apiService, "_setModifyUseCaseOutput", new Object[]{filled(new ApiModifyDomainServiceOutput())}, ""),
                Arguments.of(apiDomainService, "_setModifyOutput", new Object[]{filled(new Api())}, ""),
                Arguments.of(apiController, "_setCancelUseCaseInput", new Object[]{filled(new ApiCancelRequest())}, ""),
                Arguments.of(apiController, "_setCancelResponse", new Object[]{filled(new ApiCancelUseCaseOutput())}, ""),
                Arguments.of(apiService, "_setCancelDomainServiceInput", new Object[]{filled(new ApiCancelUseCaseInput())}, ""),
                Arguments.of(apiService, "_setCancelUseCaseOutput", new Object[]{filled(new ApiCancelDomainServiceOutput())}, ""),
                Arguments.of(apiDomainService, "_setCancelOutput", new Object[]{filled(new Api())}, ""),
                Arguments.of(apiController, "_setScrollUseCaseInput", new Object[]{filled(new ApiScrollRequest())}, ""),
                Arguments.of(apiController, "_setScrollResponse",
                        new Object[]{scrollOutput(new ApiScrollUseCaseOutput(), new ApiScrollUseCaseOutput.Row())}, ""),
                Arguments.of(apiService, "_setScrollDomainServiceInput", new Object[]{filled(new ApiScrollUseCaseInput())}, ""),
                Arguments.of(apiService, "_setScrollUseCaseOutput",
                        new Object[]{scrollOutput(new ApiScrollDomainServiceOutput(), new ApiScrollDomainServiceOutput.Row())}, ""),
                Arguments.of(apiDomainService, "_setScrollQueryInput", new Object[]{filled(new ApiScrollDomainServiceInput())}, ""),
                // 등록할 때 번호는 DB가 매기고 cancelYn은 N으로 채움. 수정할 때 cancelYn은 조회한 값 그대로 둠
                Arguments.of(apiDomainService, "_setRegisterApi", new Object[]{filled(new ApiRegisterDomainServiceInput())}, "apiId,cancelYn"),
                Arguments.of(apiDomainService, "_setModifyApi",
                        new Object[]{filled(new ApiModifyDomainServiceInput()), new Api()}, "cancelYn"));
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("받는 쪽의 모든 칸이 원본의 같은 이름 칸과 같음")
    @MethodSource("copies")
    void 모든_칸이_채워짐(Object owner, String method, Object[] args, String filledSeparately) {
        Object target = ReflectionTestUtils.invokeMethod(owner, method, args);

        Map<String, Object> copied = values(target);
        List.of(filledSeparately.split(",")).forEach(copied::remove);
        Map<String, Object> source = values(args[0]);
        assertThat(copied).isNotEmpty().doesNotContainValue(null)
                .allSatisfy((name, value) -> assertThat(source).containsEntry(name, value));
    }

    @Test
    @DisplayName("조회한 Slice는 행의 모든 칸, 건수, 다음 여부가 옮겨짐")
    void 조회한_Slice() {
        ApiScrollQueryReaderOutput row = new ApiScrollQueryReaderOutput();
        filled(row);

        Object output = ReflectionTestUtils.invokeMethod(new ApiDomainService(null, null, null, null), "_setScrollOutput",
                new SliceImpl<>(List.of(row), Pageable.ofSize(1), true));

        assertThat(values(row)).isNotEmpty().doesNotContainValue(null);
        assertThat(values(output)).isEqualTo(Map.of("grid", List.of(values(row)), "totalElements", 1L, "hasNext", true));
    }

    /** 목록 조회의 출력. grid에 모든 칸을 채운 행 하나를 넣음 */
    private static Object scrollOutput(Object output, Object row) {
        filled(output);
        ReflectionTestUtils.setField(output, "grid", List.of(filled(row)));
        return output;
    }

    /** 모든 칸에 서로 다른 값을 넣음. 목록(grid)은 부르는 쪽이 채움 */
    private static Object filled(Object dto) {
        long number = 1;
        for (Field field : fields(dto)) {
            Class<?> type = field.getType();
            if (type == List.class) {
                continue;
            }
            Object value = field.getName();
            if (type == Long.class || type == long.class) {
                value = number++;
            } else if (type == int.class) {
                value = (int) number++;
            } else if (type == boolean.class) {
                value = true;
            }
            ReflectionTestUtils.setField(dto, field.getName(), value);
        }
        return dto;
    }

    /** 부모 클래스의 칸까지. 등록/수정 기록 칸(BaseEntity)은 옮기는 값이 아니라 저장할 때 채워지므로 뺌 */
    private static List<Field> fields(Object dto) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> type = dto.getClass(); type != Object.class && type != BaseEntity.class; type = type.getSuperclass()) {
            fields.addAll(List.of(type.getDeclaredFields()));
        }
        return fields;
    }

    private static Map<String, Object> values(Object dto) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Field field : fields(dto)) {
            Object value = ReflectionTestUtils.getField(dto, field.getName());
            // 목록은 행의 칸까지 비교함 (행의 클래스는 계층마다 다름)
            values.put(field.getName(), value instanceof List<?> rows ? rows.stream().map(DtoCopyTest::values).toList() : value);
        }
        return values;
    }
}
