package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;

/**
 * 라우트 목록 조회(GET /api/api/scroll): 순서, 이어 읽기, 조건, 응답 모양, 입력 오류 (실제 PostgreSQL, Docker가 없으면 건너뜀).
 * 질의 문자열을 적은 그대로 보내려고 JDK HttpClient를 씀.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"gateway.admin.enabled=true",
        "gateway.route.source=properties", "gateway.admin.timeout=60s",
        // 첫 연결은 클래스를 읽는 시간까지 더해져, 느린 디스크에서는 10초를 넘기도 함
        "gateway.database.pool.max-acquire-time=40s", "gateway.database.connect-timeout=20s",
        "gateway.database.statement-timeout=20s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class ApiScrollTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private final ObjectMapper objectMapper = new ObjectMapper();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    @BeforeEach
    void reset() {
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis RESTART IDENTITY;");
    }

    /* ===== 보조 ===== */

    private static void insert(long id, String identification, String name, String httpMethod, String serviceName, String cancelYn) {
        PostgresTestContainer.executeAsOwner("INSERT INTO tagw.apis (id, api_identification, api_name, http_method, request_path,"
                + " service_name, cancel_yn, created_by, last_modified_by) VALUES (" + id + ", '" + identification + "', '" + name + "', '"
                + httpMethod + "', '/app/" + serviceName + "/" + id + "', '" + serviceName + "', "
                + (cancelYn == null ? "NULL" : "'" + cancelYn + "'") + ", 'E1', 'E2');");
    }

    private static void insertActive(long... ids) {
        for (long id : ids) {
            insert(id, "API%07d".formatted(id), "이름 " + id, "GET", "rule", "N");
        }
    }

    private HttpResponse<String> get(String query) throws Exception {
        return send(HttpRequest.newBuilder(uri("scroll" + query)).GET());
    }

    private HttpResponse<String> post(String action, String body) throws Exception {
        return send(HttpRequest.newBuilder(uri(action)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + "/api/api/" + path);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return httpClient.send(request.header("Authorization", "Bearer " + TestJwtTokens.validToken()).timeout(LIMIT).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private JsonNode scroll(String query) throws Exception {
        HttpResponse<String> response = get(query);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode root = objectMapper.readTree(response.body());
        assertThat(root.path("status").asText()).isEqualTo("success");
        return root.path("content");
    }

    private static List<Long> ids(JsonNode content) {
        List<Long> ids = new ArrayList<>();
        content.path("grid").forEach(row -> ids.add(row.path("api_id").asLong()));
        return ids;
    }

    private void assertError(HttpResponse<String> response, int status, String errorCode, String extraMessage) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        JsonNode content = objectMapper.readTree(response.body()).path("content");
        assertThat(content.path("errorCode").asText()).isEqualTo(errorCode);
        assertThat(content.path("extraMessage").asText()).isEqualTo(extraMessage);
    }

    /* ===== 순서와 이어 읽기 ===== */

    @ParameterizedTest(name = "page_size={0} → {1}, has_next={2}")
    @DisplayName("번호 오름차순이고, 읽을 행이 더 있을 때만 has_next가 true임 (행 4건)")
    @CsvSource({"3, 2 5 7, true", "4, 2 5 7 9, false", "5, 2 5 7 9, false"})
    void 순서와_다음_여부(int pageSize, String expected, boolean hasNext) throws Exception {
        insertActive(7, 2, 9, 5);

        JsonNode content = scroll("?page_size=" + pageSize);

        assertThat(ids(content)).containsExactlyElementsOf(Stream.of(expected.split(" ")).map(Long::valueOf).toList());
        assertThat(content.path("has_next").isBoolean()).isTrue();
        assertThat(content.path("has_next").asBoolean()).isEqualTo(hasNext);
        assertThat(content.path("total_elements").asInt()).isEqualTo(ids(content).size());
    }

    @Test
    @DisplayName("마지막 번호로 이어 읽으면 빠지거나 겹치는 행이 없고, 취소한 행과 cancel_yn이 빈 행은 나오지 않음")
    void 이어_읽기() throws Exception {
        insertActive(1, 2, 4, 6, 7);
        insert(3, "API0000003", "취소", "GET", "rule", "Y");
        insert(5, "API0000005", "빈 값", "GET", "rule", null);
        insert(8, "API0000008", "취소", "GET", "rule", "Y");

        List<Long> read = new ArrayList<>();
        List<Boolean> hasNexts = new ArrayList<>();
        long lastApiId = 0;
        do {
            JsonNode content = scroll("?page_size=2&last_api_id=" + lastApiId);
            read.addAll(ids(content));
            hasNexts.add(content.path("has_next").asBoolean());
            lastApiId = read.get(read.size() - 1);
        } while (hasNexts.get(hasNexts.size() - 1) && hasNexts.size() < 10);

        assertThat(read).containsExactly(1L, 2L, 4L, 6L, 7L);
        assertThat(hasNexts).containsExactly(true, true, false);
    }

    @Test
    @DisplayName("등록한 라우트의 번호를 목록에서 찾아 취소하면 목록에서 빠짐")
    void 등록_조회_취소() throws Exception {
        for (String service : List.of("bond-order", "rule")) {
            String identification = "rule".equals(service) ? "API0000002" : "API0000001";
            assertThat(post("register", "{\"api_identification\":\"" + identification + "\",\"api_name\":\"채권 주문\",\"http_method\":\"ALL\","
                    + "\"request_path\":\"/app/" + service + "/**\",\"service_name\":\"" + service + "\"}").statusCode()).isEqualTo(200);
        }
        JsonNode content = scroll("?page_size=10&service_name=rule");
        assertThat(ids(content)).hasSize(1);

        assertThat(post("cancel", "{\"api_id\":" + ids(content).get(0) + "}").statusCode()).isEqualTo(200);

        assertThat(ids(scroll("?page_size=10&service_name=rule"))).isEmpty();
        assertThat(ids(scroll("?page_size=10"))).hasSize(1);
    }

    /* ===== 조건 ===== */

    static Stream<Arguments> conditions() {
        return Stream.of(
                Arguments.of("식별자 포함, 대소문자 무시", "api_identification", "pi000001", List.of(10L, 11L)),
                Arguments.of("이름 포함, 대소문자 무시", "api_name", "ORDER", List.of(1L, 2L)),
                Arguments.of("한글 이름", "api_name", "채권", List.of(1L)),
                Arguments.of("이름의 공백", "api_name", "order 목록", List.of(1L)),
                Arguments.of("서비스 포함, 대소문자 무시", "service_name", "Bond", List.of(1L, 2L)),
                Arguments.of("메서드 일치", "http_method", "POST", List.of(2L)),
                Arguments.of("메서드는 일부만 같으면 찾지 않음", "http_method", "POS", List.of()),
                Arguments.of("메서드는 대소문자를 가림", "http_method", "post", List.of()),
                Arguments.of("%는 글자", "api_name", "0%", List.of(3L)),
                Arguments.of("_는 글자", "api_name", "a_b", List.of(5L)),
                Arguments.of("역슬래시는 글자", "api_name", "c\\d", List.of(7L)),
                Arguments.of("역슬래시와 %가 이어짐", "api_name", "\\%", List.of(9L)),
                Arguments.of("작은따옴표", "api_name", "' OR '1'='1", List.of()),
                Arguments.of("맞는 행 없음", "service_name", "none", List.of()),
                Arguments.of("빈 값은 조건 없음", "api_name", "", List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L)),
                Arguments.of("공백은 조건 없음", "http_method", " ", List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L)));
    }

    @ParameterizedTest(name = "{0}: {1}={2}")
    @DisplayName("조건에 맞는 행만 나옴")
    @MethodSource("conditions")
    void 조건(String name, String key, String value, List<Long> expected) throws Exception {
        insert(1, "API0000001", "채권 Order 목록", "GET", "bond-order", "N");
        insert(2, "API0000002", "order register", "POST", "bond-order", "N");
        insert(3, "API0000003", "50% 할인", "GET", "rule", "N");
        insert(4, "API0000004", "500 할인", "GET", "rule", "N");
        insert(5, "API0000005", "a_b", "GET", "rule", "N");
        insert(6, "API0000006", "axb", "GET", "rule", "N");
        insert(7, "API0000007", "c\\d", "GET", "rule", "N");
        insert(8, "API0000008", "cd", "GET", "rule", "N");
        insert(9, "API0000009", "e\\%f", "GET", "rule", "N");
        insertActive(10, 11);

        JsonNode content = scroll("?page_size=100&" + key + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8));

        assertThat(ids(content)).isEqualTo(expected);
        assertThat(content.path("has_next").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("조건 여러 개와 이어 읽을 번호는 모두 맞아야 함")
    void 조건을_함께_씀() throws Exception {
        insert(1, "API0000001", "주문", "GET", "bond-order", "N");
        insert(2, "API0000002", "주문", "GET", "bond-order", "Y");
        insert(3, "API0000003", "주문", "POST", "bond-order", "N");
        insert(4, "API0000004", "주문", "GET", "bond-order", "N");
        insert(5, "API0000005", "주문", "GET", "rule", "N");
        insert(6, "API0000006", "주문", "GET", "bond-order", "N");

        String conditions = "&api_name=" + URLEncoder.encode("주문", StandardCharsets.UTF_8)
                + "&http_method=GET&service_name=bond&api_identification=api";
        JsonNode content = scroll("?page_size=1&last_api_id=1" + conditions);

        assertThat(ids(content)).containsExactly(4L);
        assertThat(content.path("has_next").asBoolean()).isTrue();
    }

    /* ===== 응답 모양 ===== */

    @Test
    @DisplayName("응답 칸은 snake_case이고 행마다 6칸이 모두 채워짐. 등록/수정 기록 칸과 취소 여부는 없음")
    void 응답_칸() throws Exception {
        insert(3, "API0000003", "룰 조회", "GET", "rule", "N");

        JsonNode content = scroll("?page_size=10");

        assertThat(content.fieldNames()).toIterable().containsExactlyInAnyOrder("grid", "total_elements", "has_next");
        assertThat(content.path("grid")).hasSize(1);
        assertThat(content.path("grid").get(0)).isEqualTo(objectMapper.readTree("{\"api_id\":3,\"api_identification\":\"API0000003\","
                + "\"api_name\":\"룰 조회\",\"http_method\":\"GET\",\"request_path\":\"/app/rule/3\",\"service_name\":\"rule\"}"));
    }

    @Test
    @DisplayName("행이 없으면 200이고 grid는 빈 배열, has_next는 false")
    void 행이_없음() throws Exception {
        assertThat(scroll("?page_size=10")).isEqualTo(
                objectMapper.readTree("{\"grid\":[],\"total_elements\":0,\"has_next\":false}"));
    }

    /* ===== 입력 오류 ===== */

    @ParameterizedTest(name = "\"{0}\" → {1}·{2}")
    @DisplayName("입력 오류의 상태, 코드, 문구")
    @CsvSource(delimiter = '|', value = {
            "''|400|0001|필수 입력 파라미터가 누락되었습니다. - 페이지사이즈",
            "?page_size=0|400|0001|필수 입력 파라미터가 누락되었습니다. - 페이지사이즈",
            "?page_size=|400|0001|필수 입력 파라미터가 누락되었습니다. - 페이지사이즈",
            "?page_size=10&last_api_id=abc|400|0003|입력값이 유효하지 않습니다. - 칸 형식 오류 - last_api_id",
            "?page_size=10&last_api_id|400|0003|입력값이 유효하지 않습니다. - 질의 형식 오류 - last_api_id ('=' 없음)",
            "?page_size=-1|500|9999|Page size must not be less than one"})
    void 입력_오류(String query, int status, String errorCode, String extraMessage) throws Exception {
        assertError(get(query), status, errorCode, extraMessage);
    }

    @Test
    @DisplayName("질의에 잘못된 % 표기가 있으면 서버가 주소를 읽다가 400으로 거절하고 본문이 없음")
    void 잘못된_퍼센트_표기() throws Exception {
        String response = raw("/api/api/scroll?page_size=10&api_name=%zz");

        assertThat(response).startsWith("HTTP/1.1 400 ");
        assertThat(response.substring(response.indexOf("\r\n\r\n") + 4)).isEmpty();
    }

    /** JDK HttpClient는 잘못된 주소를 보내지 못해 소켓에 직접 씀. 서버가 연결을 닫을 때까지 읽음 */
    private String raw(String target) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout((int) LIMIT.toMillis());
            socket.getOutputStream().write(("GET " + target + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nAuthorization: Bearer "
                    + TestJwtTokens.validToken() + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
