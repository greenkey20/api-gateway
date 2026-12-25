package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.database.ApiRepository;
import com.tradegene.api_gateway.commandservice.infrastructure.config.DatabaseConfig;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.PostgresTestContainer;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.NonBlocking;

/**
 * API 목록 저장소 테스트 (실제 PostgreSQL, Docker가 없으면 건너뜀). 표는 개발 DB에 적용한 SQL로 만들고 앱 권한만 있는 계정으로 접속함.
 * 저장된 값은 저장소를 거치지 않고 표 주인 계정의 SQL로도 확인함.
 * 연결을 1개로 줄여 두어, 연결을 돌려주지 않는 경우가 있으면 다음 호출이 실패함. 제한 시간은 짧게 줄임 (기본값 확인 = DatabaseConfigTest).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gateway.database.pool.max-size=1",
        "gateway.database.pool.max-acquire-time=2s",
        "gateway.database.statement-timeout=1s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
class ApiStoreTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static final String REGISTRANT = "E10001";

    private static final String MODIFIER = "E20002";

    private static final LocalDateTime OLD_TIME = LocalDateTime.of(2001, 2, 3, 4, 5, 6);

    @Autowired
    private ApiStore apiStore;

    @Autowired
    private ApiReader apiReader;

    @Autowired
    private ApiRepository apiRepository;

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private ConnectionPool connectionPool;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    @BeforeEach
    void clear() {
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis;");
    }

    /* ===== 보조 ===== */

    private static Api api(String httpMethod, String requestPath) {
        Api api = new Api();
        api.setApiIdentification("API0000001");
        api.setApiName("채권 주문");
        api.setHttpMethod(httpMethod);
        api.setRequestPath(requestPath);
        api.setServiceName("bond-order");
        return api;
    }

    private Api register(Api api) {
        return apiStore.save(api, REGISTRANT).block(LIMIT);
    }

    private Api modify(Api api) {
        return apiStore.save(api, MODIFIER).block(LIMIT);
    }

    private Api find(Long apiId) {
        return apiReader.findByApiId(apiId).block(LIMIT);
    }

    private List<Long> findIdsByCancelYn(String cancelYn) {
        return apiReader.findByCancelYn(cancelYn).map(Api::getApiId).collectList().block(LIMIT);
    }

    private static String sql(String sql) {
        return PostgresTestContainer.executeAsOwner(sql);
    }

    private static int rowCount() {
        return Integer.parseInt(sql("SELECT count(*) FROM tagw.apis;"));
    }

    /** DB에 저장된 시각 (드라이버를 거치지 않은 값). */
    private static LocalDateTime storedTime(String column, Long apiId) {
        return LocalDateTime.parse(sql("SELECT to_char(" + column + ", 'YYYY-MM-DD\"T\"HH24:MI:SS.US') FROM tagw.apis WHERE id = "
                + apiId + ";"));
    }

    private static void assertDomainException(Throwable error, ErrorInfo errorInfo, String field) {
        assertThat(error).isInstanceOf(DomainException.class).hasMessage(errorInfo.getMessage() + " - " + field);
        assertThat(((DomainException) error).getErrorInfo()).isEqualTo(errorInfo);
    }

    /* ===== 표 ===== */

    @Test
    @DisplayName("표를 만드는 SQL을 다시 실행해도 표 3개와 저장된 행이 그대로임")
    void DDL_재실행() {
        Long apiId = register(api("GET", "/app/a/**")).getApiId();

        PostgresTestContainer.applyDdl();

        assertThat(sql("SELECT string_agg(tablename, ',' ORDER BY tablename) FROM pg_tables WHERE schemaname = 'tagw';"))
                .isEqualTo("api_authorities,api_policies,apis");
        assertThat(findIdsByCancelYn("N")).containsExactly(apiId);
    }

    /* ===== 등록 ===== */

    @Test
    @DisplayName("등록: 모든 칸이 저장되고 cancel_yn=N, 감사 칸 4개는 넘긴 값이 아니라 사번과 저장 시각. 넘긴 객체는 그대로임")
    void 등록() {
        Api input = api("POST", "/app/bond-order/**");
        input.setCancelYn("Y");
        input.setCreatedBy("someone");
        input.setCreatedAt(OLD_TIME);
        input.setLastModifiedBy("someone");
        input.setLastModifiedAt(OLD_TIME);

        LocalDateTime before = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        Api saved = register(input);
        LocalDateTime after = LocalDateTime.now(ZoneOffset.UTC);

        assertThat(saved.getApiId()).isNotNull();
        assertThat(sql("SELECT api_identification, api_name, http_method, request_path, service_name, cancel_yn, created_by,"
                + " last_modified_by FROM tagw.apis WHERE id = " + saved.getApiId() + ";"))
                .isEqualTo("API0000001|채권 주문|POST|/app/bond-order/**|bond-order|N|" + REGISTRANT + "|" + REGISTRANT);
        assertThat(storedTime("created_at", saved.getApiId())).isBetween(before, after);
        assertThat(storedTime("last_modified_at", saved.getApiId())).isEqualTo(storedTime("created_at", saved.getApiId()));

        assertThat(input.getApiId()).isNull();
        assertThat(input.getCancelYn()).isEqualTo("Y");
        assertThat(input.getCreatedBy()).isEqualTo("someone");
        assertThat(input.getLastModifiedAt()).isEqualTo(OLD_TIME);
    }

    @Test
    @DisplayName("조회: 돌려준 객체와 다시 조회한 객체가 같고(시각은 마이크로초까지), 없는 번호는 빈 결과임")
    void 조회() {
        Api saved = register(api("GET", "/app/a/**"));

        assertThat(find(saved.getApiId())).isEqualTo(saved);
        assertThat(find(saved.getApiId() + 1)).isNull();
    }

    @Test
    @DisplayName("JVM 시간대가 한국이어도 시각은 UTC로 저장됨")
    void 시각은_UTC() {
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
        try {
            LocalDateTime before = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
            Api saved = register(api("GET", "/app/a/**"));
            LocalDateTime after = LocalDateTime.now(ZoneOffset.UTC);

            assertThat(storedTime("created_at", saved.getApiId())).isBetween(before, after);
            assertThat(storedTime("last_modified_at", saved.getApiId())).isBetween(before, after);
            assertThat(find(saved.getApiId())).isEqualTo(saved);
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    @DisplayName("저장 1건의 결과가 블로킹 검출 대상 스레드(이벤트 루프)에서 나옴")
    void 이벤트_루프에서_실행() {
        AtomicReference<Thread> thread = new AtomicReference<>();

        apiStore.save(api("GET", "/app/a/**"), REGISTRANT)
                .doOnNext(saved -> thread.set(Thread.currentThread()))
                .block(LIMIT);

        assertThat(thread.get()).isInstanceOf(NonBlocking.class);
    }

    /* ===== 수정·취소 ===== */

    @Test
    @DisplayName("수정: 넘긴 칸과 last_modified_*만 바뀌고, created_*는 다른 값을 넘겨도 DB 값이 남음. 넘긴 객체는 그대로임")
    void 수정() {
        Long apiId = register(api("GET", "/app/a/**")).getApiId();
        LocalDateTime createdAt = storedTime("created_at", apiId);
        Api input = find(apiId);
        input.setApiName("새 이름");
        input.setCreatedBy("someone");
        input.setCreatedAt(OLD_TIME);

        Api modified = modify(input);

        assertThat(modified.getApiId()).isEqualTo(apiId);
        assertThat(sql("SELECT api_name, request_path, cancel_yn, created_by, last_modified_by FROM tagw.apis;"))
                .isEqualTo("새 이름|/app/a/**|N|" + REGISTRANT + "|" + MODIFIER);
        assertThat(storedTime("created_at", apiId)).isEqualTo(createdAt);
        assertThat(storedTime("last_modified_at", apiId)).isAfter(createdAt).isEqualTo(modified.getLastModifiedAt());
        assertThat(input.getLastModifiedBy()).isEqualTo(REGISTRANT);
    }

    @Test
    @DisplayName("관찰: 없는 번호의 수정은 오류가 나지 않고 행도 생기지 않음 (Spring Data R2DBC 동작 → 부르는 쪽이 먼저 조회해야 함)")
    void 없는_번호_수정() {
        Api input = api("GET", "/app/a/**");
        input.setApiId(999_999_999L);
        input.setCancelYn("N");

        assertThat(modify(input).getApiId()).isEqualTo(999_999_999L);
        assertThat(rowCount()).isZero();
    }

    @Test
    @DisplayName("취소: 행은 남고 cancel_yn=Y가 됨. findByCancelYn(N)에서는 빠지고 번호로는 찾음")
    void 취소() {
        Long activeId = register(api("GET", "/app/a/**")).getApiId();
        Api canceling = register(api("GET", "/app/b/**"));
        canceling.setCancelYn("Y");

        modify(canceling);

        assertThat(findIdsByCancelYn("N")).containsExactly(activeId);
        assertThat(findIdsByCancelYn("Y")).containsExactly(canceling.getApiId());
        assertThat(find(canceling.getApiId()).getLastModifiedBy()).isEqualTo(MODIFIER);
    }

    /* ===== 거절 ===== */

    @ParameterizedTest(name = "사번 \"{0}\"")
    @DisplayName("사번이 비면 등록·수정 모두 구독할 때 0001 오류이고 DB는 바뀌지 않음")
    @NullSource
    @ValueSource(strings = {"", "   "})
    void 사번_없음_거절(String employeeNumber) {
        Api saved = register(api("GET", "/app/a/**"));
        saved.setApiName("새 이름");

        // 구독 전에는 예외가 나지 않음
        Mono<Api> registering = apiStore.save(api("GET", "/app/b/**"), employeeNumber);
        Mono<Api> modifying = apiStore.save(saved, employeeNumber);

        assertDomainException(catchThrowable(() -> registering.block(LIMIT)), ErrorInfo.ERROR_0001, "사번");
        assertDomainException(catchThrowable(() -> modifying.block(LIMIT)), ErrorInfo.ERROR_0001, "사번");
        assertThat(sql("SELECT api_name, last_modified_by FROM tagw.apis;")).isEqualTo("채권 주문|" + REGISTRANT);
    }

    @ParameterizedTest(name = "취소 여부 \"{0}\"")
    @DisplayName("수정할 때 취소 여부가 Y·N이 아니면 구독할 때 0003 오류이고 DB는 바뀌지 않음")
    @NullSource
    @ValueSource(strings = {"", "y", "X"})
    void 취소_여부_거절(String cancelYn) {
        Api saved = register(api("GET", "/app/a/**"));
        saved.setCancelYn(cancelYn);

        Mono<Api> modifying = apiStore.save(saved, MODIFIER);

        assertDomainException(catchThrowable(() -> modifying.block(LIMIT)), ErrorInfo.ERROR_0003, "취소 여부");
        assertThat(sql("SELECT cancel_yn, last_modified_by FROM tagw.apis;")).isEqualTo("N|" + REGISTRANT);
    }

    @Test
    @DisplayName("같은 메서드·경로의 활성 행이 있으면 등록은 DuplicateKeyException, 메서드가 다르면 등록됨")
    void 활성_행_중복_거절() {
        register(api("GET", "/app/a/**"));

        Throwable error = catchThrowable(() -> register(api("GET", "/app/a/**")));

        assertThat(error).isInstanceOf(DuplicateKeyException.class).hasMessageContaining("apis_ux01");
        assertThat(rowCount()).isEqualTo(1);
        assertThat(register(api("POST", "/app/a/**")).getApiId()).isNotNull();
    }

    @Test
    @DisplayName("취소한 행과 같은 메서드·경로로 다시 등록할 수 있고, 그 뒤 취소한 행을 되살리면 DuplicateKeyException")
    void 취소_뒤_재등록() {
        Api canceled = register(api("GET", "/app/a/**"));
        canceled.setCancelYn("Y");
        modify(canceled);

        Api registeredAgain = register(api("GET", "/app/a/**"));

        assertThat(registeredAgain.getApiId()).isNotEqualTo(canceled.getApiId());
        assertThat(findIdsByCancelYn("N")).containsExactly(registeredAgain.getApiId());

        canceled.setCancelYn("N");
        assertThat(catchThrowable(() -> modify(canceled))).isInstanceOf(DuplicateKeyException.class);
        assertThat(findIdsByCancelYn("Y")).containsExactly(canceled.getApiId());
    }

    @Test
    @DisplayName("앱 계정은 행을 지울 수 없음 (DELETE 권한 없음)")
    void 삭제_권한_없음() {
        Long apiId = register(api("GET", "/app/a/**")).getApiId();

        Throwable error = catchThrowable(() -> apiRepository.deleteById(apiId).block(LIMIT));

        assertThat(error).hasStackTraceContaining("permission denied for table apis");
        assertThat(rowCount()).isEqualTo(1);
    }

    /* ===== 연결 풀·제한 시간 ===== */

    @Test
    @DisplayName("풀이 다 차면 연결 얻기 제한 시간(2초) 뒤 오류이고, 연결을 돌려주면 다시 됨")
    void 풀이_찼을_때() {
        Connection held = connectionPool.create().block(LIMIT);
        try {
            long started = System.nanoTime();
            Throwable error = catchThrowable(() -> findIdsByCancelYn("N"));
            Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

            assertThat(error).hasStackTraceContaining("Connection acquisition timed out");
            // 풀이 한 번 더 시도하는 시간까지 합쳐서 2초여야 함 (시도마다 2초면 4초가 됨)
            assertThat(elapsed).isBetween(Duration.ofMillis(1900), Duration.ofSeconds(3));
        } finally {
            Mono.from(held.close()).block(LIMIT);
        }

        assertThat(findIdsByCancelYn("N")).isEmpty();
    }

    @Test
    @DisplayName("오래 걸리는 SQL은 제한 시간(1초) 뒤 DB가 중단하고, 연결은 풀로 돌아와 다시 쓸 수 있음")
    void 긴_쿼리_중단() {
        long started = System.nanoTime();
        Throwable error = catchThrowable(() -> databaseClient.sql("SELECT pg_sleep(30)").fetch().all().then().block(LIMIT));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(error).hasStackTraceContaining("canceling statement due to statement timeout");
        assertThat(elapsed).isBetween(Duration.ofMillis(900), Duration.ofSeconds(5));
        assertThat(sql("SELECT count(*) FROM pg_stat_activity WHERE application_name = 'api-gateway' AND state = 'active';"))
                .isEqualTo("0");
        assertThat(findIdsByCancelYn("N")).isEmpty();
    }

    @Test
    @DisplayName("풀의 연결이 1개일 때 DB가 끊어도 다음 호출은 새 연결을 맺어 실패하지 않음")
    void 끊긴_연결_복구() {
        findIdsByCancelYn("N");
        assertThat(sql("SELECT count(pg_terminate_backend(pid)) FROM pg_stat_activity WHERE application_name = 'api-gateway';"))
                .isNotEqualTo("0");

        // 끊겼다는 신호가 게이트웨이에 닿을 시간을 줌. 그 뒤 첫 호출부터 성공해야 함
        await().pollDelay(Duration.ofMillis(300)).until(() -> true);
        assertThat(findIdsByCancelYn("N")).isEmpty();
    }

    @Test
    @DisplayName("한 번 쓰면 연결을 1개만 만들고, 컨텍스트가 끝나면 풀이 닫히고 DB 쪽 연결도 없어짐")
    void 종료할_때_풀_닫힘() {
        AtomicReference<ConnectionPool> closedPool = new AtomicReference<>();
        AtomicReference<Integer> backend = new AtomicReference<>();

        new ApplicationContextRunner()
                .withUserConfiguration(DatabaseConfig.class)
                .withInitializer(context ->
                        context.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance()))
                .withPropertyValues(
                        "gateway.database.url=" + PostgresTestContainer.url(),
                        "gateway.database.username=" + PostgresTestContainer.APP_ROLE,
                        "gateway.database.password=" + PostgresTestContainer.APP_PASSWORD,
                        "gateway.database.pool.max-size=5",
                        "gateway.database.pool.max-acquire-time=5s",
                        "gateway.database.connect-timeout=5s",
                        "gateway.database.statement-timeout=5s")
                .run(context -> {
                    ConnectionPool pool = context.getBean(ConnectionPool.class);
                    closedPool.set(pool);
                    backend.set(DatabaseClient.create(pool).sql("SELECT pg_backend_pid()")
                            .mapValue(Integer.class).one().block(LIMIT));
                    // 쓰는 만큼만 연결을 만듦 (미리 여러 개 만들지 않음)
                    assertThat(pool.getMetrics().orElseThrow().allocatedSize()).isEqualTo(1);
                    assertThat(sql("SELECT count(*) FROM pg_stat_activity WHERE pid = " + backend.get() + ";")).isEqualTo("1");
                });

        assertThat(closedPool.get().isDisposed()).isTrue();
        await().atMost(LIMIT).untilAsserted(() ->
                assertThat(sql("SELECT count(*) FROM pg_stat_activity WHERE pid = " + backend.get() + ";")).isEqualTo("0"));
    }
}
