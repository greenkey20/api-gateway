package com.tradegene.api_gateway.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import com.tradegene.api_gateway.commandservice.infrastructure.adapter.dto.ApiScrollRequest;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;

import reactor.core.publisher.Mono;

/** 질의 문자열을 객체로 바꾸는 규칙과 오류 문구 (starter의 리졸버와 같음). */
class QueryStringArgumentResolverTest {

    // Spring Boot가 만드는 ObjectMapper와 같이 모르는 칸을 무시함
    private final QueryStringArgumentResolver resolver = new QueryStringArgumentResolver(Jackson2ObjectMapperBuilder.json().build());

    @SuppressWarnings("unused")
    void handler(@QueryString ApiScrollRequest request, ApiScrollRequest other) {
    }

    private static MethodParameter parameter(int index) throws NoSuchMethodException {
        return new MethodParameter(QueryStringArgumentResolverTest.class.getDeclaredMethod("handler",
                ApiScrollRequest.class, ApiScrollRequest.class), index);
    }

    private ApiScrollRequest resolve(String query) throws Exception {
        URI uri = URI.create("http://localhost/api/api/scroll" + query);
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.method(HttpMethod.GET, uri));
        return (ApiScrollRequest) resolver.resolveArgument(parameter(0), null, exchange).block(Duration.ofSeconds(10));
    }

    private static ApiScrollRequest request(int pageSize, Long lastApiId, String apiName) {
        ApiScrollRequest request = new ApiScrollRequest();
        request.setPageSize(pageSize);
        request.setLastApiId(lastApiId);
        request.setApiName(apiName);
        return request;
    }

    @Test
    @DisplayName("@QueryString이 붙은 인자만 맡음")
    void 맡는_인자() throws Exception {
        assertThat(resolver.supportsParameter(parameter(0))).isTrue();
        assertThat(resolver.supportsParameter(parameter(1))).isFalse();
    }

    static Stream<Arguments> queries() {
        return Stream.of(
                Arguments.of("질의 없음", "", request(0, null, null)),
                Arguments.of("빈 질의", "?", request(0, null, null)),
                Arguments.of("여러 칸", "?page_size=10&last_api_id=7&api_name=a", request(10, 7L, "a")),
                Arguments.of("+는 공백", "?api_name=a+b", request(0, null, "a b")),
                Arguments.of("%2B는 더하기", "?api_name=a%2Bb", request(0, null, "a+b")),
                Arguments.of("한글", "?api_name=%EC%B1%84%EA%B6%8C", request(0, null, "채권")),
                Arguments.of("값 속의 &와 =", "?api_name=a%26b%3Dc=d", request(0, null, "a&b=c=d")),
                Arguments.of("값 속의 따옴표와 역슬래시", "?api_name=%22a%22%5Cb", request(0, null, "\"a\"\\b")),
                Arguments.of("같은 키는 마지막 값", "?page_size=1&page_size=2", request(2, null, null)),
                Arguments.of("빈 조각은 건너뜀", "?&page_size=3&&", request(3, null, null)),
                Arguments.of("빈 값", "?last_api_id=&api_name=", request(0, null, "")),
                Arguments.of("모르는 칸은 무시함", "?page_size=4&none=1", request(4, null, null)));
    }

    /** ApiScrollRequest의 equals는 부모의 칸을 보지 않아 칸마다 비교함 */
    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("질의 문자열이 칸에 들어감")
    @MethodSource("queries")
    void 해석(String name, String query, ApiScrollRequest expected) throws Exception {
        assertThat(resolve(query)).usingRecursiveComparison().isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("형식 오류는 0003이고 칸 이름을 알려 줌")
    @CsvSource(delimiter = '|', value = {
            "?last_api_id=abc|칸 형식 오류 - last_api_id",
            "?page_size=1.5x|칸 형식 오류 - page_size",
            "?page_size=99999999999|칸 형식 오류 - page_size",
            "?page_size=1&api_name|질의 형식 오류 - api_name ('=' 없음)"})
    void 형식_오류(String query, String detail) {
        assertThatThrownBy(() -> resolve(query)).isInstanceOfSatisfying(DomainException.class, e -> {
            assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0003);
            assertThat(e.getMessage()).isEqualTo(ErrorInfo.ERROR_0003.getMessage() + " - " + detail);
        });
    }

    @Test
    @DisplayName("잘못된 % 표기는 0003이고, 던지지 않고 오류 신호로 돌려줌")
    void 잘못된_퍼센트_표기() throws Exception {
        // java.net.URI는 잘못된 % 표기를 받지 않아 질의만 바꿔치기함
        URI uri = mock(URI.class);
        when(uri.getRawQuery()).thenReturn("api_name=%zz");
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        when(request.getURI()).thenReturn(uri);
        ServerWebExchange exchange = mock(ServerWebExchange.class);
        when(exchange.getRequest()).thenReturn(request);

        Mono<Object> result = resolver.resolveArgument(parameter(0), null, exchange);

        assertThatThrownBy(() -> result.block(Duration.ofSeconds(10))).isInstanceOf(DomainException.class)
                .hasMessage(ErrorInfo.ERROR_0003.getMessage() + " - 질의 형식 오류 - 잘못된 % 표기");
    }
}
