package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.TransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.reactive.TransactionSynchronization;
import org.springframework.transaction.reactive.TransactionSynchronizationManager;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.web.RequestAttributes;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.NonBlocking;
import reactor.core.scheduler.Schedulers;

/**
 * Mono를 돌려주는 메서드의 @Transactional과 tagw.apis 표 잠금 (실제 PostgreSQL, Docker가 없으면 건너뜀).
 * 앱은 SELECT, INSERT, UPDATE 권한만 있는 계정으로 접속함.
 * 블로킹 검출 대상 스레드(parallel)에서 구독함 → 트랜잭션 처리에 블로킹이 있으면 실패함.
 */
@SpringBootTest(properties = {"gateway.database.pool.max-size=5", "gateway.database.statement-timeout=20s",
        // 첫 연결은 클래스를 읽는 시간까지 더해져, 느린 디스크에서는 10초를 넘기도 함
        "gateway.database.pool.max-acquire-time=40s", "gateway.database.connect-timeout=20s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
class ApiTransactionTest {

    private static final Duration LIMIT = Duration.ofSeconds(40);

    private static final String REGISTRANT = "E10001";

    @Autowired
    private TransactionTestService transactionTestService;

    @Autowired
    private ApiReader apiReader;

    @Autowired
    private ConnectionPool connectionPool;

    @Autowired
    private List<TransactionManager> transactionManagers;

    /** 관리 API의 application service처럼 메서드에 @Transactional을 붙인 테스트용 서비스 */
    static class TransactionTestService {

        private final ApiStore apiStore;

        private final ApiReader apiReader;

        TransactionTestService(ApiStore apiStore, ApiReader apiReader) {
            this.apiStore = apiStore;
            this.apiReader = apiReader;
        }

        /** 저장한 뒤 beforeCommit을 실행하고, 커밋이 끝나면 events에 적음 */
        @Transactional
        public Mono<Api> save(Api api, Mono<Void> beforeCommit, Queue<String> events) {
            return TransactionSynchronizationManager.forCurrentTransaction()
                    .doOnNext(manager -> manager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public Mono<Void> afterCommit() {
                            return Mono.fromRunnable(() -> events.add("커밋"));
                        }
                    }))
                    .then(apiStore.save(api))
                    .flatMap(saved -> beforeCommit.thenReturn(saved));
        }

        @Transactional
        public Mono<Api> saveAndFail(Api api, RuntimeException error) {
            return apiStore.save(api).then(Mono.error(error));
        }

        /** 비교용: @Transactional이 없음 */
        public Mono<Api> saveAndFailWithoutTransaction(Api api, RuntimeException error) {
            return apiStore.save(api).then(Mono.error(error));
        }

        @Transactional
        public Mono<Api> saveBoth(Api first, Api second) {
            return apiStore.save(first).then(Mono.defer(() -> apiStore.save(second)));
        }

        /** 표를 잠그고 저장한 뒤, release가 끝날 때까지 커밋하지 않음 */
        @Transactional
        public Mono<Api> lockAndSave(Api api, Mono<Void> release) {
            return apiStore.lock().then(Mono.defer(() -> apiStore.save(api)))
                    .flatMap(saved -> release.thenReturn(saved));
        }

        /** 표를 잠근 뒤 조회한 활성 행의 경로 */
        @Transactional
        public Mono<List<String>> lockAndFindPaths() {
            return apiStore.lock().thenMany(Flux.defer(() -> apiReader.findByCancelYn("N"))).map(Api::getRequestPath).collectList();
        }
    }

    @TestConfiguration
    static class Config {

        @Bean
        TransactionTestService transactionTestService(ApiStore apiStore, ApiReader apiReader) {
            return new TransactionTestService(apiStore, apiReader);
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    @BeforeEach
    void clear() {
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis;");
    }

    /* ===== 보조 ===== */

    private static Api api(String requestPath) {
        Api api = new Api();
        api.setApiIdentification("API0000001");
        api.setApiName("채권 주문");
        api.setHttpMethod("ALL");
        api.setRequestPath(requestPath);
        api.setServiceName("bond-order");
        api.setCancelYn("N");
        return api;
    }

    /** 로그인 아이디를 Context에 넣고 블로킹 검출 대상 스레드에서 구독함 */
    private static <T> Mono<T> onParallel(Mono<T> mono) {
        return mono.contextWrite(context -> context.put(RequestAttributes.EMPLOYEE_NUMBER, REGISTRANT))
                .subscribeOn(Schedulers.parallel());
    }

    private static String sql(String sql) {
        return PostgresTestContainer.executeAsOwner(sql);
    }

    private static String rowCount() {
        return sql("SELECT count(*) FROM tagw.apis;");
    }

    /** 앱 계정이 tagw.apis에 대해 쥐고 있거나(true) 기다리는(false) 표 잠금의 수 */
    private static String lockCount(boolean granted) {
        return sql("SELECT count(*) FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid"
                + " WHERE l.relation = 'tagw.apis'::regclass AND l.mode = 'ShareRowExclusiveLock' AND l.granted = " + granted
                + " AND a.usename = '" + PostgresTestContainer.APP_ROLE + "';");
    }

    /** 넘긴 연결에서 조회함. 트랜잭션에 참여하지 않음 */
    private static Mono<Long> countOn(Connection connection) {
        return Flux.from(connection.createStatement("SELECT count(*) FROM tagw.apis").execute())
                .flatMap(result -> result.map((row, metadata) -> row.get(0, Long.class)))
                .single();
    }

    /* ===== @Transactional ===== */

    @Test
    @DisplayName("트랜잭션 관리자는 R2dbcTransactionManager 하나이고 게이트웨이의 연결 풀을 씀. @Transactional이 붙은 서비스는 프록시임")
    void 트랜잭션_관리자() {
        assertThat(transactionManagers).singleElement().isInstanceOf(R2dbcTransactionManager.class);
        assertThat(((R2dbcTransactionManager) transactionManagers.get(0)).getConnectionFactory()).isSameAs(connectionPool);
        assertThat(AopUtils.isAopProxy(transactionTestService)).isTrue();
    }

    @Test
    @DisplayName("저장 뒤 오류 신호가 나면 저장이 되돌려지고 오류는 그대로 나옴. @Transactional이 없으면 행이 남음")
    void 오류_신호면_되돌림() {
        DomainException error = new DomainException(ErrorInfo.ERROR_0002, "테스트");
        Api api = api("/app/a/**");

        Throwable thrown = catchThrowable(() -> onParallel(transactionTestService.saveAndFail(api, error)).block(LIMIT));

        assertThat(thrown).isSameAs(error);
        // 번호가 있으므로 INSERT까지는 실행됨
        assertThat(api.getApiId()).isNotNull();
        assertThat(rowCount()).isEqualTo("0");

        assertThat(catchThrowable(() -> onParallel(
                transactionTestService.saveAndFailWithoutTransaction(api("/app/a/**"), error)).block(LIMIT))).isSameAs(error);
        assertThat(rowCount()).isEqualTo("1");
    }

    @Test
    @DisplayName("두 번째 저장을 DB가 거절하면 첫 번째 저장도 되돌려짐")
    void DB_오류면_모두_되돌림() {
        Api first = api("/app/a/**");

        Throwable thrown = catchThrowable(
                () -> onParallel(transactionTestService.saveBoth(first, api("/app/a/**"))).block(LIMIT));

        assertThat(thrown).isInstanceOf(DuplicateKeyException.class);
        assertThat(first.getApiId()).isNotNull();
        assertThat(rowCount()).isEqualTo("0");
    }

    @Test
    @DisplayName("부른 쪽은 커밋이 끝난 뒤에 결과를 받고, 그 시점에 다른 연결에서도 행이 보임. 커밋 전에는 보이지 않음")
    void 결과를_받으면_이미_커밋됨() {
        Queue<String> events = new ConcurrentLinkedQueue<>();
        AtomicReference<Long> beforeCommit = new AtomicReference<>();
        AtomicReference<Thread> thread = new AtomicReference<>();
        // 트랜잭션이 쓰는 연결과 겹치지 않게 미리 하나를 쥐고 있음
        Connection other = connectionPool.create().block(LIMIT);
        try {
            Long afterResult = onParallel(transactionTestService
                    .save(api("/app/a/**"), Mono.defer(() -> countOn(other)).doOnNext(beforeCommit::set).then(), events)
                    .doOnNext(saved -> {
                        events.add("결과");
                        thread.set(Thread.currentThread());
                    })
                    .flatMap(saved -> countOn(other))).block(LIMIT);

            assertThat(beforeCommit.get()).isZero();
            assertThat(afterResult).isEqualTo(1L);
        } finally {
            Mono.from(other.close()).block(LIMIT);
        }

        assertThat(events).containsExactly("커밋", "결과");
        assertThat(thread.get()).isInstanceOf(NonBlocking.class);
        assertThat(sql("SELECT created_by, last_modified_by FROM tagw.apis;")).isEqualTo(REGISTRANT + "|" + REGISTRANT);
    }

    /* ===== 표 잠금 ===== */

    @Test
    @DisplayName("앱 계정의 표 권한은 SELECT, INSERT, UPDATE뿐이고, 이 권한으로 표를 잠그고 저장할 수 있음")
    void 앱_계정으로_잠금() {
        assertThat(sql("SELECT string_agg(p, ',' ORDER BY p) FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE',"
                + " 'TRUNCATE', 'REFERENCES', 'TRIGGER', 'MAINTAIN']) p"
                + " WHERE has_table_privilege('" + PostgresTestContainer.APP_ROLE + "', 'tagw.apis', p);"))
                .isEqualTo("INSERT,SELECT,UPDATE");

        Api saved = onParallel(transactionTestService.lockAndSave(api("/app/a/**"), Mono.empty())).block(LIMIT);

        assertThat(sql("SELECT id FROM tagw.apis;")).isEqualTo(String.valueOf(saved.getApiId()));
        // 커밋하면 잠금이 풀림
        assertThat(lockCount(true)).isEqualTo("0");
    }

    @Test
    @DisplayName("한 트랜잭션이 표를 잠근 동안 조회는 기다리지 않고, 같은 잠금을 요청한 트랜잭션은 기다렸다가 앞에서 저장한 행을 봄")
    void 잠금을_쥔_동안() throws Exception {
        Sinks.Empty<Void> release = Sinks.empty();
        CompletableFuture<Api> first =
                onParallel(transactionTestService.lockAndSave(api("/app/a/**"), release.asMono())).toFuture();
        CompletableFuture<List<String>> second;
        try {
            await().atMost(LIMIT).untilAsserted(() -> assertThat(lockCount(true)).isEqualTo("1"));

            // 조회: 끝난 뒤에도 앞 트랜잭션이 잠금을 쥐고 있고, 아직 커밋하지 않은 행은 보이지 않음
            assertThat(onParallel(apiReader.findByCancelYn("N").collectList()).block(LIMIT)).isEmpty();
            assertThat(lockCount(true)).isEqualTo("1");

            second = onParallel(transactionTestService.lockAndFindPaths()).toFuture();
            await().atMost(LIMIT).untilAsserted(() -> assertThat(lockCount(false)).isEqualTo("1"));
            assertThat(first).isNotDone();
            assertThat(second).isNotDone();

            // 기다리는 잠금이 있어도 조회는 기다리지 않음
            assertThat(onParallel(apiReader.findByCancelYn("N").collectList()).block(LIMIT)).isEmpty();
            assertThat(lockCount(false)).isEqualTo("1");
        } finally {
            release.tryEmitEmpty();
        }

        assertThat(first.get(LIMIT.toSeconds(), TimeUnit.SECONDS).getApiId()).isNotNull();
        assertThat(second.get(LIMIT.toSeconds(), TimeUnit.SECONDS)).containsExactly("/app/a/**");
    }
}
