package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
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
import com.tradegene.api_gateway.web.RequestAttributes;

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
        api.setCancelYn("N");
        return api;
    }

    /** 로그인 아이디를 Context에 넣어 저장함. null이면 넣지 않음. */
    private Mono<Api> save(Api api, String employeeNumber) {
        return apiStore.save(api).contextWrite(
                context -> employeeNumber == null ? context : context.put(RequestAttributes.EMPLOYEE_NUMBER, employeeNumber));
    }

    private Api register(Api api) {
        return save(api, REGISTRANT).block(LIMIT);
    }

    private Api modify(Api api) {
        return save(api, MODIFIER).block(LIMIT);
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

    /** DB에 저장된 글자 그대로의 시각 (드라이버를 거치지 않은 값). */
    private static LocalDateTime storedTime(String column, Long apiId) {
        return LocalDateTime.parse(sql("SELECT " + column + "::text FROM tagw.apis WHERE id = " + apiId + ";").replace(' ', 'T'));
    }

    /** 한국 시각 (UTC+9). JVM 시간대와 관계없음. */
    private static LocalDateTime nowInKorea() {
        return LocalDateTime.ofInstant(Instant.now(), ZoneOffset.ofHours(9)).truncatedTo(ChronoUnit.MICROS);
    }

    /** 다른 예외로 감싸이지 않고 그대로 나와야 전역 예외 처리가 0001로 응답함 */
    private static void assertRequired(Throwable error) {
        assertThat(error).isExactlyInstanceOf(DomainException.class)
                .hasMessage(ErrorInfo.ERROR_0001.getMessage() + " - 아이디");
        assertThat(((DomainException) error).getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0001);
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
    @DisplayName("등록: 모든 칸이 저장되고, 등록자와 수정자는 로그인 아이디, 두 시각은 같은 저장 시각(한국 시각)임. 번호와 기록 칸은 넘긴 객체에 채워짐")
    void 등록() {
        Api input = api("POST", "/app/bond-order/**");

        LocalDateTime before = nowInKorea();
        Api saved = register(input);
        LocalDateTime after = nowInKorea();

        assertThat(saved).isSameAs(input);
        assertThat(saved.getApiId()).isNotNull();
        assertThat(sql("SELECT api_identification, api_name, http_method, request_path, service_name, cancel_yn, created_by,"
                + " last_modified_by FROM tagw.apis WHERE id = " + saved.getApiId() + ";"))
                .isEqualTo("API0000001|채권 주문|POST|/app/bond-order/**|bond-order|N|" + REGISTRANT + "|" + REGISTRANT);
        assertThat(storedTime("created_at", saved.getApiId())).isBetween(before, after).isEqualTo(saved.getCreatedAt());
        assertThat(storedTime("last_modified_at", saved.getApiId())).isEqualTo(saved.getCreatedAt())
                .isEqualTo(saved.getLastModifiedAt());
    }

    /** equals는 BaseEntity의 칸을 보지 않으므로 칸마다 비교함 */
    @Test
    @DisplayName("조회: 저장한 객체와 다시 조회한 객체는 기록 칸까지 모두 같고(시각은 마이크로초까지), 없는 번호는 빈 결과임")
    void 조회() {
        Api saved = register(api("GET", "/app/a/**"));

        assertThat(find(saved.getApiId())).usingRecursiveComparison().isEqualTo(saved);
        assertThat(find(saved.getApiId() + 1)).isNull();
    }

    @ParameterizedTest(name = "JVM 시간대 {0}")
    @DisplayName("JVM 시간대와 관계없이 등록과 수정 시각은 DB에 한국 시각으로 저장됨")
    @ValueSource(strings = {"UTC", "America/New_York"})
    void 시각은_한국_시각(String jvmTimeZone) {
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(jvmTimeZone));
        try {
            LocalDateTime before = nowInKorea();
            Api saved = register(api("GET", "/app/a/**"));
            LocalDateTime registered = nowInKorea();

            assertThat(storedTime("created_at", saved.getApiId())).isBetween(before, registered);
            assertThat(storedTime("last_modified_at", saved.getApiId())).isBetween(before, registered);
            assertThat(find(saved.getApiId())).usingRecursiveComparison().isEqualTo(saved);

            modify(saved);

            assertThat(storedTime("created_at", saved.getApiId())).isBetween(before, registered);
            assertThat(storedTime("last_modified_at", saved.getApiId())).isBetween(registered, nowInKorea());
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    @DisplayName("저장 1건의 결과가 블로킹 검출 대상 스레드(이벤트 루프)에서 나옴")
    void 이벤트_루프에서_실행() {
        AtomicReference<Thread> thread = new AtomicReference<>();

        save(api("GET", "/app/a/**"), REGISTRANT)
                .doOnNext(saved -> thread.set(Thread.currentThread()))
                .block(LIMIT);

        assertThat(thread.get()).isInstanceOf(NonBlocking.class);
    }

    /* ===== 수정·취소 ===== */

    @Test
    @DisplayName("수정: 넘긴 칸과 최종 수정자, 최종 수정 시각만 바뀌고, 등록자와 등록 시각은 비워서 넘겨도 DB 값이 남음")
    void 수정() {
        Long apiId = register(api("GET", "/app/a/**")).getApiId();
        LocalDateTime createdAt = storedTime("created_at", apiId);
        Api input = api("GET", "/app/a/**");
        input.setApiId(apiId);
        input.setApiName("새 이름");
        assertThat(input.getCreatedBy()).isNull();

        LocalDateTime before = nowInKorea();
        Api modified = modify(input);
        LocalDateTime after = nowInKorea();

        assertThat(modified.getApiId()).isEqualTo(apiId);
        assertThat(sql("SELECT api_name, request_path, cancel_yn, created_by, last_modified_by FROM tagw.apis;"))
                .isEqualTo("새 이름|/app/a/**|N|" + REGISTRANT + "|" + MODIFIER);
        assertThat(storedTime("created_at", apiId)).isEqualTo(createdAt);
        assertThat(storedTime("last_modified_at", apiId)).isBetween(before, after).isAfter(createdAt)
                .isEqualTo(modified.getLastModifiedAt());
    }

    @Test
    @DisplayName("관찰: 바뀐 값이 없어도 저장하면 최종 수정자와 최종 수정 시각이 바뀜")
    void 바뀐_값이_없는_수정() {
        Long apiId = register(api("GET", "/app/a/**")).getApiId();

        modify(find(apiId));

        assertThat(sql("SELECT created_by, last_modified_by FROM tagw.apis;")).isEqualTo(REGISTRANT + "|" + MODIFIER);
        assertThat(storedTime("last_modified_at", apiId)).isAfter(storedTime("created_at", apiId));
    }

    @Test
    @DisplayName("관찰: 없는 번호의 수정은 오류가 나지 않고 행도 생기지 않음 (Spring Data R2DBC 동작 → 부르는 쪽이 먼저 조회해야 함)")
    void 없는_번호_수정() {
        Api input = api("GET", "/app/a/**");
        input.setApiId(999_999_999L);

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

    @ParameterizedTest(name = "로그인 아이디 \"{0}\"")
    @DisplayName("로그인 아이디가 없거나 비거나 공백이면 등록과 수정 모두 구독할 때 0001 오류이고 DB는 바뀌지 않음")
    @NullSource
    @ValueSource(strings = {"", "   "})
    void 로그인_아이디_없음_거절(String employeeNumber) {
        Api saved = register(api("GET", "/app/a/**"));
        saved.setApiName("새 이름");

        // 구독 전에는 예외가 나지 않음
        Mono<Api> registering = save(api("GET", "/app/b/**"), employeeNumber);
        Mono<Api> modifying = save(saved, employeeNumber);

        assertRequired(catchThrowable(() -> registering.block(LIMIT)));
        assertRequired(catchThrowable(() -> modifying.block(LIMIT)));
        assertThat(sql("SELECT api_name, last_modified_by FROM tagw.apis;")).isEqualTo("채권 주문|" + REGISTRANT);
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
