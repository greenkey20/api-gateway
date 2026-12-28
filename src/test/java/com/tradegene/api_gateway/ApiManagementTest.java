package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.tradegene.api_gateway.commandservice.application.dto.ApiCancelUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiModifyUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiRegisterUseCaseInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiRegisterUseCaseOutput;
import com.tradegene.api_gateway.commandservice.application.ports.in.ApiUseCase;
import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.web.RequestAttributes;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Signal;
import reactor.core.scheduler.Schedulers;

/**
 * API 등록, 수정, 취소를 실제 PostgreSQL에 저장함 (Docker가 없으면 건너뜀). 겹쳐 온 요청은 표 잠금으로 차례로 처리함.
 * 블로킹 검출 대상 스레드(parallel)에서 구독함 → 처리 도중 블로킹이 있으면 실패함.
 */
@SpringBootTest(properties = {"gateway.route.source=database",
        "gateway.database.pool.max-size=5", "gateway.database.statement-timeout=20s",
        // 첫 연결은 클래스를 읽는 시간까지 더해져, 느린 디스크에서는 10초를 넘기도 함
        "gateway.database.pool.max-acquire-time=40s", "gateway.database.connect-timeout=20s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@DirtiesContext
class ApiManagementTest {

    private static final Duration LIMIT = Duration.ofSeconds(40);

    private static final String REGISTRANT = "E10001";

    private static final String MODIFIER = "E20002";

    // 30초마다의 재적재가 끼어들지 않게 함. 이 컨텍스트는 다른 테스트가 도는 동안에도 남아 있어 그쪽 로그에도 섞임
    @MockitoBean
    private RouteSchedulerImpl routeScheduler;

    @Autowired
    private ApiUseCase apiUseCase;

    @Autowired
    private RouteUseCase routeUseCase;

    @Autowired
    private ConnectionPool connectionPool;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    @BeforeEach
    void clear() {
        sql("TRUNCATE tagw.apis;");
    }

    /* ===== 보조 ===== */

    private static ApiRegisterUseCaseInput registerInput(String identification, String httpMethod, String requestPath, String serviceName) {
        ApiRegisterUseCaseInput input = new ApiRegisterUseCaseInput();
        input.setApiIdentification(identification);
        input.setApiName("테스트");
        input.setHttpMethod(httpMethod);
        input.setRequestPath(requestPath);
        input.setServiceName(serviceName);
        return input;
    }

    private static ApiRegisterUseCaseInput serviceInput(String identification, String serviceName) {
        return registerInput(identification, "ALL", "/app/" + serviceName + "/**", serviceName);
    }

    private static ApiModifyUseCaseInput modifyInput(Long apiId, String identification, String httpMethod, String requestPath,
            String serviceName) {
        ApiModifyUseCaseInput input = new ApiModifyUseCaseInput();
        input.setApiId(apiId);
        input.setApiIdentification(identification);
        input.setApiName("바꾼 이름");
        input.setHttpMethod(httpMethod);
        input.setRequestPath(requestPath);
        input.setServiceName(serviceName);
        return input;
    }

    private static ApiCancelUseCaseInput cancelInput(Long apiId) {
        ApiCancelUseCaseInput input = new ApiCancelUseCaseInput();
        input.setApiId(apiId);
        return input;
    }

    private static <T> Mono<T> as(String employeeNumber, Mono<T> mono) {
        return mono.contextWrite(context -> context.put(RequestAttributes.EMPLOYEE_NUMBER, employeeNumber))
                .subscribeOn(Schedulers.parallel());
    }

    private Long register(ApiRegisterUseCaseInput input) {
        return as(REGISTRANT, apiUseCase.register(input)).map(ApiRegisterUseCaseOutput::getApiId).block(LIMIT);
    }

    private static void assertInvalidTransaction(Throwable thrown) {
        assertThat(thrown).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0002));
    }

    private static String sql(String sql) {
        return PostgresTestContainer.executeAsOwner(sql);
    }

    /** 표의 모든 칸을 번호 순으로 이어 붙인 값. 저장 전후에 바뀐 것이 있는지 볼 때 씀 */
    private static String wholeTable() {
        return sql("SELECT * FROM tagw.apis ORDER BY id;");
    }

    private static String lockCount(boolean granted) {
        return sql("SELECT count(*) FROM pg_locks WHERE relation = 'tagw.apis'::regclass"
                + " AND mode = 'ShareRowExclusiveLock' AND granted = " + granted + ";");
    }

    /** 다른 트랜잭션이 표를 잠그고 있는 동안 whileLocked를 실행하고 잠금을 풂 */
    private void withTableLocked(Runnable whileLocked) {
        Connection connection = connectionPool.create().block(LIMIT);
        try {
            Mono.from(connection.beginTransaction()).block(LIMIT);
            Mono.from(connection.createStatement("LOCK TABLE tagw.apis IN SHARE ROW EXCLUSIVE MODE").execute())
                    .flatMap(result -> Mono.from(result.getRowsUpdated())).block(LIMIT);
            whileLocked.run();
        } finally {
            Mono.from(connection.rollbackTransaction()).then(Mono.from(connection.close())).block(LIMIT);
        }
    }

    /* ===== 저장한 값 ===== */

    @Test
    @DisplayName("등록하면 입력한 값과 등록/수정 기록 칸 4개가 저장되고, 수정하면 등록자와 등록 시각은 그대로이고 수정자와 수정 시각만 바뀜")
    void 등록과_수정의_저장_값() {
        LocalDateTime before = LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusSeconds(1);

        Long apiId = register(serviceInput("API0000001", "bond-order"));

        assertThat(sql("SELECT id, api_identification, api_name, http_method, request_path, service_name, cancel_yn FROM tagw.apis;"))
                .isEqualTo(apiId + "|API0000001|테스트|ALL|/app/bond-order/**|bond-order|N");
        assertThat(sql("SELECT created_by, last_modified_by, created_at = last_modified_at FROM tagw.apis;"))
                .isEqualTo(REGISTRANT + "|" + REGISTRANT + "|t");
        String createdAt = sql("SELECT created_at FROM tagw.apis;");
        assertThat(LocalDateTime.parse(createdAt.replace(' ', 'T')))
                .isBetween(before, LocalDateTime.now(ZoneId.of("Asia/Seoul")).plusSeconds(1));

        as(MODIFIER, apiUseCase.modify(modifyInput(apiId, "API0000002", "GET", "/app/rule/api/{id}", "rule"))).block(LIMIT);

        assertThat(sql("SELECT id, api_identification, api_name, http_method, request_path, service_name, cancel_yn FROM tagw.apis;"))
                .isEqualTo(apiId + "|API0000002|바꾼 이름|GET|/app/rule/api/{id}|rule|N");
        assertThat(sql("SELECT created_by, created_at, last_modified_by, last_modified_at > created_at FROM tagw.apis;"))
                .isEqualTo(REGISTRANT + "|" + createdAt + "|" + MODIFIER + "|t");
    }

    @Test
    @DisplayName("취소하면 행은 남고 cancel_yn만 Y가 됨. 취소한 것과 같은 식별자와 경로로 다시 등록할 수 있음")
    void 취소와_다시_등록() {
        register(serviceInput("API0000001", "bond-order"));
        Long apiId = register(serviceInput("API0000002", "rule"));

        as(MODIFIER, apiUseCase.cancel(cancelInput(apiId))).block(LIMIT);

        assertThat(sql("SELECT cancel_yn, api_identification, request_path, created_by, last_modified_by FROM tagw.apis WHERE id = " + apiId + ";"))
                .isEqualTo("Y|API0000002|/app/rule/**|" + REGISTRANT + "|" + MODIFIER);

        Long again = register(serviceInput("API0000002", "rule"));
        assertThat(again).isNotEqualTo(apiId);
        assertThat(sql("SELECT count(*) FROM tagw.apis WHERE cancel_yn = 'N';")).isEqualTo("2");
    }

    /* ===== 거절하면 저장하지 않음 ===== */

    static Stream<Arguments> invalidTransactions() {
        return Stream.of(
                invalid("경로 중복 등록", apiId -> useCase -> useCase.register(
                        registerInput("API0000009", "GET", "/app/rule/api/{no}", "rule"))),
                invalid("식별자 중복 등록", apiId -> useCase -> useCase.register(serviceInput("API0000001", "portfolio"))),
                invalid("섞인 방식 등록", apiId -> useCase -> useCase.register(serviceInput("API0000009", "rule"))),
                invalid("경로 중복 수정", apiId -> useCase -> useCase.modify(
                        modifyInput(apiId, "API0000001", "GET", "/app/rule/api/{no}", "rule"))),
                invalid("없는 번호 수정", apiId -> useCase -> useCase.modify(
                        modifyInput(999_999L, "API0000009", "ALL", "/app/portfolio/**", "portfolio"))),
                invalid("없는 번호 취소", apiId -> useCase -> useCase.cancel(cancelInput(999_999L))));
    }

    private static Arguments invalid(String name, Function<Long, Function<ApiUseCase, Mono<?>>> call) {
        return Arguments.of(name, call);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("업무 규칙에 맞지 않으면 0002이고 표는 그대로임")
    @MethodSource("invalidTransactions")
    void 규칙_위반은_저장하지_않음(String name, Function<Long, Function<ApiUseCase, Mono<?>>> call) {
        Long apiId = register(serviceInput("API0000001", "bond-order"));
        register(registerInput("API0000002", "GET", "/app/rule/api/{id}", "rule"));
        String before = wholeTable();

        assertInvalidTransaction(catchThrowable(() -> as(MODIFIER, call.apply(apiId).apply(apiUseCase)).block(LIMIT)));

        assertThat(wholeTable()).isEqualTo(before);
    }

    @Test
    @DisplayName("이미 취소된 행의 수정과 취소, 마지막 활성 행의 취소는 0002이고 표는 그대로임")
    void 취소된_행과_마지막_행() {
        Long cancelled = register(serviceInput("API0000001", "bond-order"));
        Long last = register(serviceInput("API0000002", "rule"));
        as(MODIFIER, apiUseCase.cancel(cancelInput(cancelled))).block(LIMIT);
        String before = wholeTable();

        assertInvalidTransaction(catchThrowable(() -> as(MODIFIER, apiUseCase.cancel(cancelInput(cancelled))).block(LIMIT)));
        assertInvalidTransaction(catchThrowable(() -> as(MODIFIER, apiUseCase.modify(
                modifyInput(cancelled, "API0000001", "ALL", "/app/bond-order/**", "bond-order"))).block(LIMIT)));
        assertInvalidTransaction(catchThrowable(() -> as(MODIFIER, apiUseCase.cancel(cancelInput(last))).block(LIMIT)));

        assertThat(wholeTable()).isEqualTo(before);
    }

    @Test
    @DisplayName("SQL로 직접 넣은 행: 형식이 틀린 활성 행과 메서드와 경로가 같거나, cancel_yn이 빈 행을 고치면 0002이고 표는 그대로임")
    void 직접_넣은_행() {
        register(serviceInput("API0000001", "bond-order"));
        Long other = register(serviceInput("API0000002", "rule"));
        sql("INSERT INTO tagw.apis (api_identification, http_method, request_path, service_name, cancel_yn)"
                + " VALUES ('WRONG', 'ALL', '/app/portfolio/**', 'portfolio', 'N');");
        Long empty = Long.valueOf(sql("INSERT INTO tagw.apis (api_identification, http_method, request_path, service_name)"
                + " VALUES ('API0000004', 'ALL', '/app/common/**', 'common') RETURNING id;"));
        String before = wholeTable();

        for (Mono<?> call : List.of(apiUseCase.register(serviceInput("API0000005", "portfolio")),
                apiUseCase.modify(modifyInput(other, "API0000002", "ALL", "/app/portfolio/**", "portfolio")),
                apiUseCase.modify(modifyInput(empty, "API0000004", "ALL", "/app/common/**", "common")),
                apiUseCase.cancel(cancelInput(empty)))) {
            assertInvalidTransaction(catchThrowable(() -> as(MODIFIER, call).block(LIMIT)));
        }

        assertThat(wholeTable()).isEqualTo(before);
    }

    @Test
    @DisplayName("로그인 아이디 없이 저장소까지 가면 등록, 수정, 취소 모두 0001로 거절되고 표는 그대로임")
    void 로그인_아이디_없음() {
        Long apiId = register(serviceInput("API0000001", "bond-order"));
        register(serviceInput("API0000002", "rule"));
        String before = wholeTable();

        for (Mono<?> call : List.of(apiUseCase.register(serviceInput("API0000003", "portfolio")),
                apiUseCase.modify(modifyInput(apiId, "API0000001", "ALL", "/app/bond-order/**", "bond-order")),
                apiUseCase.cancel(cancelInput(apiId)))) {
            assertThat(catchThrowable(() -> call.subscribeOn(Schedulers.parallel()).block(LIMIT)))
                    .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0001))
                    .hasMessageEndingWith("아이디");
        }

        assertThat(wholeTable()).isEqualTo(before);
    }

    /* ===== 겹쳐 온 요청 ===== */

    /** 두 요청. 먼저 넣어 둔 두 행(bond-order, portfolio)의 번호를 받아 만듦 */
    static Stream<Arguments> concurrentRequests() {
        return Stream.of(
                concurrent("섞인 등록 방식",
                        (useCase, ids) -> useCase.register(serviceInput("API0000003", "rule")),
                        (useCase, ids) -> useCase.register(registerInput("API0000004", "GET", "/app/rule/api/x", "rule")), 3),
                concurrent("같은 식별자",
                        (useCase, ids) -> useCase.register(serviceInput("API0000003", "rule")),
                        (useCase, ids) -> useCase.register(serviceInput("API0000003", "rule-query")), 3),
                concurrent("변수 이름만 다른 경로",
                        (useCase, ids) -> useCase.register(registerInput("API0000003", "GET", "/app/rule/api/{id}", "rule")),
                        (useCase, ids) -> useCase.register(registerInput("API0000004", "GET", "/app/rule/api/{no}", "rule")), 3),
                concurrent("같은 경로로 수정과 등록",
                        (useCase, ids) -> useCase.modify(modifyInput(ids.get(0), "API0000001", "ALL", "/app/rule/**", "rule")),
                        (useCase, ids) -> useCase.register(serviceInput("API0000003", "rule")), null),
                concurrent("남은 두 행을 취소",
                        (useCase, ids) -> useCase.cancel(cancelInput(ids.get(0))),
                        (useCase, ids) -> useCase.cancel(cancelInput(ids.get(1))), 1));
    }

    private interface Request {
        Mono<?> call(ApiUseCase apiUseCase, List<Long> ids);
    }

    private static Arguments concurrent(String name, Request first, Request second, Integer activeRows) {
        return Arguments.of(name, first, second, activeRows);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("함께 저장되면 안 되는 두 요청이 겹치면 하나만 저장되고 다른 하나는 0002")
    @MethodSource("concurrentRequests")
    void 겹친_요청은_하나만_저장됨(String name, Request first, Request second, Integer activeRows) throws Exception {
        List<Long> ids = List.of(register(serviceInput("API0000001", "bond-order")), register(serviceInput("API0000002", "portfolio")));
        CompletableFuture<?>[] requests = new CompletableFuture<?>[2];

        // 두 요청이 모두 잠금을 기다리게 한 뒤 풀어, 반드시 겹치게 함
        withTableLocked(() -> {
            requests[0] = as(REGISTRANT, first.call(apiUseCase, ids)).materialize().toFuture();
            requests[1] = as(MODIFIER, second.call(apiUseCase, ids)).materialize().toFuture();
            await().atMost(LIMIT).untilAsserted(() -> assertThat(lockCount(false)).isEqualTo("2"));
        });

        List<Throwable> errors = Stream.of(requests)
                .map(request -> ((Signal<?>) request.orTimeout(LIMIT.toSeconds(), TimeUnit.SECONDS).join()).getThrowable())
                .filter(error -> error != null).toList();
        assertThat(errors).singleElement().satisfies(ApiManagementTest::assertInvalidTransaction);
        if (activeRows != null) {
            assertThat(sql("SELECT count(*) FROM tagw.apis WHERE cancel_yn = 'N';")).isEqualTo(String.valueOf(activeRows));
        }
        assertThat(sql("SELECT count(*) FROM tagw.apis WHERE cancel_yn = 'N' AND request_path = '/app/rule/**';")).isIn("0", "1");
        // 남은 행이 적재 규칙에 맞음
        as(REGISTRANT, routeUseCase.reload()).block(LIMIT);
    }

    @Test
    @DisplayName("다른 트랜잭션이 표를 잠그고 있어도 라우트 적재는 기다리지 않고 끝남")
    void 잠긴_동안_라우트_적재() {
        register(serviceInput("API0000001", "bond-order"));

        withTableLocked(() -> {
            routeUseCase.reload().block(LIMIT);
            assertThat(lockCount(true)).isEqualTo("1");
        });
    }
}
