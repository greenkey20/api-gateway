package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.web.reactive.server.WebTestClient.ResponseSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;

import io.netty.channel.ConnectTimeoutException;
import reactor.core.publisher.Mono;

/**
 * 게이트웨이 오류 응답 테스트: 기존 MSA 공통 응답 형식(ApiResponse) {"status":"error","content":{errorCode,errorMessage,extraMessage}}로 나가는지,
 * extraMessage가 starter RestErrorHandler와 같은 규칙(DomainException 문구, 처리하지 않은 예외는 예외 문구)으로 나가는지,
 * 4xx 프레임워크 예외의 사유 문구가 응답에 들어가지 않는지 확인함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class GatewayErrorResponseTest {

    private static final String EXCEPTION_TEXT = "내부-예외-문구";

    private static final String FRAMEWORK_REASON = "framework-reason-text";

    // 연결 실패 예외 문구에 들어가는 내부 주소 (응답에 나오면 안 됨)
    private static final String INTERNAL_ADDRESS = "internal-service.test/192.0.2.10:8000";

    private static final String MISSING_FIELD = "사용자 ID";

    @Autowired
    private WebTestClient webTestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @TestConfiguration
    static class ErrorRoutes {

        @Bean
        RouterFunction<ServerResponse> errorTestRoutes() {
            return route(RequestPredicates.GET("/test-error/forbidden"),
                    request -> Mono.error(new DomainException(ErrorInfo.ERROR_1002)))
                    .andRoute(RequestPredicates.GET("/test-error/missing-field"),
                            request -> Mono.error(new DomainException(ErrorInfo.ERROR_0001, MISSING_FIELD)))
                    .andRoute(RequestPredicates.GET("/test-error/runtime"),
                            request -> Mono.error(new RuntimeException(EXCEPTION_TEXT)))
                    .andRoute(RequestPredicates.GET("/test-error/bad-input"),
                            request -> Mono.error(new ServerWebInputException(FRAMEWORK_REASON)))
                    .andRoute(RequestPredicates.POST("/test-error/json-body"),
                            request -> request.bodyToMono(Map.class).flatMap(body -> ServerResponse.ok().build()))
                    .andRoute(RequestPredicates.GET("/test-error/server-status"),
                            request -> Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, FRAMEWORK_REASON)))
                    .andRoute(RequestPredicates.GET("/test-error/connect-refused"),
                            request -> Mono.error(new ConnectException("Connection refused: " + INTERNAL_ADDRESS)))
                    .andRoute(RequestPredicates.GET("/test-error/connect-timeout"),
                            request -> Mono.error(new ConnectTimeoutException("connection timed out: " + INTERNAL_ADDRESS)))
                    .andRoute(RequestPredicates.GET("/test-error/no-route"),
                            request -> Mono.error(new NoRouteToHostException("No route to host: " + INTERNAL_ADDRESS)))
                    .andRoute(RequestPredicates.GET("/test-error/connection-reset"),
                            request -> Mono.error(new SocketException("Connection reset")))
                    .andRoute(RequestPredicates.GET("/test-error/unknown-host"),
                            request -> Mono.error(new UnknownHostException(INTERNAL_ADDRESS)))
                    .andRoute(RequestPredicates.GET("/test-error/gateway-timeout"),
                            request -> Mono.error(new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, INTERNAL_ADDRESS)))
                    .andRoute(RequestPredicates.GET("/test-error/wrapped-connect"),
                            request -> Mono.error(new IllegalStateException(EXCEPTION_TEXT, new ConnectException(INTERNAL_ADDRESS))));
        }

        @Bean
        InputController inputController() {
            return new InputController();
        }
    }

    /** 요청 본문과 질의 파라미터를 받는 테스트용 컨트롤러 */
    @RestController
    static class InputController {

        @PostMapping("/test-error/body")
        Mono<String> body(@RequestBody Body body) {
            return Mono.just("ok");
        }

        @GetMapping("/test-error/query")
        Mono<String> query(@RequestParam("count") Long count) {
            return Mono.just("ok");
        }
    }

    static class Body {

        @JsonProperty("api_id")
        public Long apiId;

        public List<Body> grid;
    }

    private JsonNode exchangeJson(String path, int expectedStatus) throws Exception {
        String body = webTestClient.get().uri(path)
                .exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(body).isNotNull();
        return objectMapper.readTree(body);
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new TreeSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    @DisplayName("없는 경로는 404와 오류 코드 1003, content 칸은 errorCode·errorMessage·extraMessage 3개이고 extraMessage는 1003 문구")
    void 없는_경로_1003() throws Exception {
        JsonNode root = exchangeJson("/no-such-path", 404);

        assertThat(fieldNames(root)).containsExactlyInAnyOrder("status", "content");
        assertThat(root.path("status").asText()).isEqualTo("error");
        JsonNode content = root.path("content");
        assertThat(fieldNames(content)).containsExactlyInAnyOrder("errorCode", "errorMessage", "extraMessage");
        assertThat(content.path("errorCode").asText()).isEqualTo("1003");
        assertThat(content.path("errorMessage").asText()).isEqualTo(ErrorInfo.ERROR_1003.getMessage());
        assertThat(content.path("extraMessage").asText()).isEqualTo(ErrorInfo.ERROR_1003.getMessage());
    }

    @Test
    @DisplayName("추가 문구 없는 DomainException(1002)은 403과 오류 코드 1002, extraMessage는 1002 문구")
    void 도메인_예외_1002() throws Exception {
        JsonNode root = exchangeJson("/test-error/forbidden", 403);

        assertThat(root.path("status").asText()).isEqualTo("error");
        assertThat(root.path("content").path("errorCode").asText()).isEqualTo("1002");
        assertThat(root.path("content").path("errorMessage").asText())
                .isEqualTo(ErrorInfo.ERROR_1002.getMessage());
        assertThat(root.path("content").path("extraMessage").asText())
                .isEqualTo(ErrorInfo.ERROR_1002.getMessage());
    }

    @Test
    @DisplayName("DomainException(0001, 칸 이름)은 400·0001이고 extraMessage는 \"문구 - 칸 이름\"")
    void 도메인_예외_추가_문구_0001() throws Exception {
        JsonNode root = exchangeJson("/test-error/missing-field", 400);

        JsonNode content = root.path("content");
        assertThat(fieldNames(content)).containsExactlyInAnyOrder("errorCode", "errorMessage", "extraMessage");
        assertThat(content.path("errorCode").asText()).isEqualTo("0001");
        assertThat(content.path("errorMessage").asText()).isEqualTo(ErrorInfo.ERROR_0001.getMessage());
        assertThat(content.path("extraMessage").asText()).isEqualTo("필수 입력 파라미터가 누락되었습니다. - " + MISSING_FIELD);
    }

    @Test
    @DisplayName("처리하지 않은 예외는 500과 오류 코드 9999, content 칸 3개이고 extraMessage는 던진 예외 문구 (starter와 같음)")
    void 내부_오류_9999() throws Exception {
        JsonNode root = exchangeJson("/test-error/runtime", 500);

        assertThat(root.path("status").asText()).isEqualTo("error");
        JsonNode content = root.path("content");
        assertThat(fieldNames(content)).containsExactlyInAnyOrder("errorCode", "errorMessage", "extraMessage");
        assertThat(content.path("errorCode").asText()).isEqualTo("9999");
        assertThat(content.path("errorMessage").asText()).isEqualTo("시스템 에러가 발생하였습니다.");
        assertThat(content.path("extraMessage").asText()).isEqualTo(EXCEPTION_TEXT);
    }

    private JsonNode errorJson(ResponseSpec spec, int expectedStatus) throws Exception {
        String body = spec
                .expectStatus().isEqualTo(expectedStatus)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(body).isNotNull()
                .doesNotContain(FRAMEWORK_REASON)
                .doesNotContain("not supported");
        return objectMapper.readTree(body);
    }

    private static void assertRequestError(JsonNode root) {
        assertThat(root.path("status").asText()).isEqualTo("error");
        JsonNode content = root.path("content");
        assertThat(fieldNames(content)).containsExactlyInAnyOrder("errorCode", "errorMessage", "extraMessage");
        assertThat(content.path("errorCode").asText()).isEqualTo("1009");
        assertThat(content.path("errorMessage").asText()).isEqualTo("요청을 처리할 수 없습니다.");
        assertThat(content.path("extraMessage").asText()).isEqualTo(ErrorInfo.ERROR_1009.getMessage());
    }

    @Test
    @DisplayName("지원하지 않는 메서드는 원래 상태 405와 오류 코드 1009, extraMessage는 1009 문구이고 프레임워크 사유 문구 없음")
    void 지원하지_않는_메서드_1009() throws Exception {
        assertRequestError(errorJson(webTestClient.post().uri("/metrics/health").exchange(), 405));
    }

    @Test
    @DisplayName("지원하지 않는 Content-Type은 원래 상태 415와 오류 코드 1009")
    void 지원하지_않는_미디어_타입_1009() throws Exception {
        assertRequestError(errorJson(webTestClient.post().uri("/test-error/json-body")
                .contentType(MediaType.parseMediaType("application/x-not-supported"))
                .bodyValue("x")
                .exchange(), 415));
    }

    @Test
    @DisplayName("입력 오류(ServerWebInputException)는 400과 오류 코드 0003이고 프레임워크 사유 문구 없음")
    void 입력_오류_0003() throws Exception {
        assertInputError(errorJson(webTestClient.get().uri("/test-error/bad-input").exchange(), 400), "0003", "본문 형식 오류");
    }

    private static void assertInputError(JsonNode root, String errorCode, String detail) {
        assertThat(root.path("status").asText()).isEqualTo("error");
        JsonNode content = root.path("content");
        assertThat(content.path("errorCode").asText()).isEqualTo(errorCode);
        String errorMessage = ErrorInfo.valueOfCode(errorCode).getMessage();
        assertThat(content.path("errorMessage").asText()).isEqualTo(errorMessage);
        assertThat(content.path("extraMessage").asText()).isEqualTo(errorMessage + " - " + detail);
    }

    static Stream<Arguments> unreadableBodies() {
        return Stream.of(
                Arguments.of("깨진 JSON", "{\"api_id\":", "본문 형식 오류"),
                Arguments.of("JSON이 아님", "secret-text", "본문 형식 오류"),
                Arguments.of("숫자 칸의 글자", "{\"api_id\":\"secret-text\"}", "본문 형식 오류 - api_id"),
                Arguments.of("목록 안의 숫자 칸의 글자", "{\"grid\":[{\"api_id\":\"secret-text\"}]}", "본문 형식 오류 - api_id"),
                Arguments.of("목록 대신 글자", "{\"grid\":\"secret-text\"}", "본문 형식 오류 - grid"),
                Arguments.of("본문 없음", "", "본문 형식 오류"));
    }

    @ParameterizedTest(name = "{0} → {2}")
    @DisplayName("요청 본문을 읽지 못하면 400·0003이고 알 수 있으면 칸 이름을 붙임 (starter RestErrorHandler와 같은 문구). 입력한 값은 나오지 않음")
    @MethodSource("unreadableBodies")
    void 본문을_읽지_못함_0003(String name, String body, String detail) throws Exception {
        JsonNode root = errorJson(webTestClient.post().uri("/test-error/body").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body).exchange(), 400);

        assertInputError(root, "0003", detail);
        assertThat(root.toString()).doesNotContain("secret-text");
    }

    @Test
    @DisplayName("본문도 Content-Type도 없으면 400·0003")
    void 본문과_형식_헤더_없음_0003() throws Exception {
        assertInputError(errorJson(webTestClient.post().uri("/test-error/body").exchange(), 400), "0003", "본문 형식 오류");
    }

    @Test
    @DisplayName("필수 질의 파라미터가 없으면 400·0001과 파라미터 이름, 형이 다르면 400·0003")
    void 질의_파라미터_오류() throws Exception {
        assertInputError(errorJson(webTestClient.get().uri("/test-error/query").exchange(), 400), "0001", "count");
        assertInputError(errorJson(webTestClient.get().uri("/test-error/query?count=abc").exchange(), 400),
                "0003", "칸 형식 오류 - count");
    }

    @Test
    @DisplayName("5xx ResponseStatusException은 500과 오류 코드 9999, content 칸 3개이고 extraMessage는 그 예외의 getMessage()")
    void 서버_상태_예외_9999() throws Exception {
        JsonNode root = exchangeJson("/test-error/server-status", 500);

        JsonNode content = root.path("content");
        assertThat(fieldNames(content)).containsExactlyInAnyOrder("errorCode", "errorMessage", "extraMessage");
        assertThat(content.path("errorCode").asText()).isEqualTo("9999");
        assertThat(content.path("extraMessage").asText())
                .isEqualTo(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, FRAMEWORK_REASON).getMessage());
    }

    @ParameterizedTest(name = "{0} → {1}·{2}")
    @DisplayName("연결 실패·이름 풀이 실패는 503·1005, 504 상태 예외는 504·1006이고 extraMessage는 고정 문구라 내부 주소가 나오지 않음")
    @CsvSource({
            "/test-error/connect-refused, 503, 1005",
            "/test-error/connect-timeout, 503, 1005",
            "/test-error/no-route, 503, 1005",
            "/test-error/unknown-host, 503, 1005",
            "/test-error/gateway-timeout, 504, 1006"})
    void 연결_실패와_시간_초과(String path, int status, String errorCode) throws Exception {
        JsonNode root = exchangeJson(path, status);

        JsonNode content = root.path("content");
        assertThat(content.path("errorCode").asText()).isEqualTo(errorCode);
        assertThat(content.path("extraMessage").asText()).isEqualTo(ErrorInfo.valueOfCode(errorCode).getMessage());
        assertThat(root.toString()).doesNotContain(INTERNAL_ADDRESS).doesNotContain("192.0.2.10");
    }

    @Test
    @DisplayName("연결된 뒤 끊김(Connection reset)은 연결 실패로 보지 않고 500·9999 (처리 여부를 알 수 없음)")
    void 연결된_뒤_끊김은_9999() throws Exception {
        assertThat(exchangeJson("/test-error/connection-reset", 500).path("content").path("errorCode").asText()).isEqualTo("9999");
    }

    @Test
    @DisplayName("다른 예외 안에 든 연결 실패는 연결 실패로 보지 않고 500·9999 (원인 사슬을 뒤지지 않음)")
    void 안에_든_연결_실패는_9999() throws Exception {
        assertThat(exchangeJson("/test-error/wrapped-connect", 500).path("content").path("errorCode").asText()).isEqualTo("9999");
    }

    @Test
    @DisplayName("오류 코드 12개의 코드와 HTTP 상태가 오류 코드 표와 같고 코드가 겹치지 않음")
    void 오류_코드_표() {
        Map<String, Integer> expected = Map.ofEntries(
                Map.entry("0001", 400),
                Map.entry("0002", 400),
                Map.entry("0003", 400),
                Map.entry("1001", 401),
                Map.entry("1002", 403),
                Map.entry("1003", 404),
                Map.entry("1004", 429),
                Map.entry("1005", 503),
                Map.entry("1006", 504),
                Map.entry("1008", 503),
                Map.entry("1009", 400),
                Map.entry("9999", 500));

        ErrorInfo[] values = ErrorInfo.values();
        Map<String, Integer> actual = Arrays.stream(values)
                .collect(Collectors.toMap(ErrorInfo::getCode, errorInfo -> errorInfo.getHttpStatus().value()));

        assertThat(values).hasSize(12);
        assertThat(actual).hasSize(values.length).isEqualTo(expected);
        assertThat(Arrays.stream(values).map(ErrorInfo::getMessage))
                .allSatisfy(message -> assertThat(message).isNotBlank());
    }

    @Test
    @DisplayName("DomainException 생성자 4개의 errorInfo와 예외 문구가 starter와 같음")
    void 도메인_예외_생성자() {
        assertThat(new DomainException().getErrorInfo()).isEqualTo(ErrorInfo.ERROR_9999);
        assertThat(new DomainException().getMessage()).isNull();

        DomainException withField = new DomainException(ErrorInfo.ERROR_0001, MISSING_FIELD);
        assertThat(withField.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0001);
        assertThat(withField.getMessage()).isEqualTo("필수 입력 파라미터가 누락되었습니다. - " + MISSING_FIELD);

        assertThat(new DomainException(ErrorInfo.ERROR_1002).getMessage()).isEqualTo(ErrorInfo.ERROR_1002.getMessage());

        // 원인이 DomainException이면 그 오류 코드를 이어받고, 아니면 9999. 예외 문구는 원인 문구
        DomainException wrapped = new DomainException(withField);
        assertThat(wrapped.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0001);
        assertThat(wrapped.getMessage()).isEqualTo(withField.getMessage());
        DomainException wrappedRuntime = new DomainException(new IllegalStateException(EXCEPTION_TEXT));
        assertThat(wrappedRuntime.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_9999);
        assertThat(wrappedRuntime.getMessage()).isEqualTo(EXCEPTION_TEXT);
    }

    @Test
    @DisplayName("valueOfCode는 코드로 오류 코드를 찾고, null·공백·없는 코드는 null")
    void 코드로_찾기() {
        assertThat(ErrorInfo.valueOfCode("1009")).isEqualTo(ErrorInfo.ERROR_1009);
        assertThat(ErrorInfo.valueOfCode("9999")).isEqualTo(ErrorInfo.ERROR_9999);
        assertThat(ErrorInfo.valueOfCode(null)).isNull();
        assertThat(ErrorInfo.valueOfCode(" ")).isNull();
        assertThat(ErrorInfo.valueOfCode("1007")).isNull();
    }
}
