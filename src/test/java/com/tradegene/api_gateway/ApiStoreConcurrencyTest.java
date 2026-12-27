package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.web.RequestAttributes;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 서로 다른 사용자의 저장이 겹칠 때의 등록/수정 기록 칸 (실제 PostgreSQL, Docker가 없으면 건너뜀).
 * 이 테스트만의 컨텍스트에서 저장을 처음 부르므로 Spring Data가 저장을 준비하는 과정도 함께 확인함.
 * 블로킹 검출 대상 스레드(parallel)에서 구독함 → 준비 과정에 블로킹이 있으면 저장이 실패함.
 */
@SpringBootTest(properties = {"gateway.database.pool.max-size=5", "gateway.database.statement-timeout=20s",
        // 첫 연결은 클래스를 읽는 시간까지 더해져, 느린 디스크에서는 10초를 넘기도 함
        "gateway.database.pool.max-acquire-time=40s", "gateway.database.connect-timeout=20s"})
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
class ApiStoreConcurrencyTest {

    private static final Duration LIMIT = Duration.ofSeconds(40);

    private static final List<String> USERS = List.of("E10001", "E20002", "E30003", "E40004");

    @Autowired
    private ApiStore apiStore;

    @Autowired
    private ConnectionPool connectionPool;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis;");
    }

    /** 라우트 이름에 저장하는 사용자를 적어 두어 기록 칸과 비교함 */
    private Mono<Api> save(String employeeNumber) {
        Api api = new Api();
        api.setApiName(employeeNumber);
        api.setHttpMethod("ALL");
        api.setRequestPath("/app/" + employeeNumber + "/**");
        api.setCancelYn("N");
        return apiStore.save(api)
                .contextWrite(context -> context.put(RequestAttributes.EMPLOYEE_NUMBER, employeeNumber))
                .subscribeOn(Schedulers.parallel());
    }

    @Test
    @DisplayName("컨텍스트의 첫 저장 4건이 겹쳐도 블로킹이 없고 등록자와 수정자가 섞이지 않음")
    void 겹친_저장() {
        // 표를 잠가 네 건이 모두 INSERT에서 기다리게 한 뒤 풀어, 정말 겹치게 함
        Connection locking = connectionPool.create().block(LIMIT);
        Mono<List<Api>> saving;
        try {
            Mono.from(locking.beginTransaction()).block(LIMIT);
            Flux.from(locking.createStatement("LOCK TABLE tagw.apis IN SHARE MODE").execute())
                    .flatMap(result -> result.getRowsUpdated()).then().block(LIMIT);

            saving = Flux.fromIterable(USERS).flatMap(this::save).collectList().cache();
            saving.subscribe(saved -> { }, error -> { });
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(PostgresTestContainer.executeAsOwner(
                    "SELECT count(*) FROM pg_stat_activity WHERE application_name = 'api-gateway' AND wait_event_type = 'Lock'"
                            + " AND query LIKE 'INSERT INTO%';")).isEqualTo(String.valueOf(USERS.size())));
            Mono.from(locking.commitTransaction()).block(LIMIT);
        } finally {
            Mono.from(locking.close()).block(LIMIT);
        }

        assertThat(saving.block(LIMIT)).hasSize(USERS.size())
                .allSatisfy(api -> assertThat(List.of(api.getCreatedBy(), api.getLastModifiedBy())).containsOnly(api.getApiName()));
        assertThat(PostgresTestContainer.executeAsOwner("SELECT count(*) FROM tagw.apis"
                + " WHERE created_by = api_name AND last_modified_by = api_name;")).isEqualTo(String.valueOf(USERS.size()));
    }
}
