package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.tradegene.api_gateway.commandservice.application.ports.in.RouteUseCase;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.scheduler.RouteSchedulerImpl;
import com.tradegene.api_gateway.support.MockDownstreamServer;
import com.tradegene.api_gateway.support.MockDownstreamServer.Stub;
import com.tradegene.api_gateway.support.MockServiceAddressFilter;
import com.tradegene.api_gateway.support.PostgresTestContainer;
import com.tradegene.api_gateway.support.RedisTestContainer;
import com.tradegene.api_gateway.support.TestJwtTokens;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import reactor.blockhound.BlockingOperationError;

/**
 * 게이트웨이 여러 대가 같은 라우트를 갖는지 (실제 PostgreSQL과 Redis): 신호로 바로, 신호가 없으면 주기적 재적재로 맞춰짐.
 * 신호만 보는 테스트는 주기를 끈 2대로, 주기를 보는 테스트는 실제 @Scheduled가 도는 2대로 함.
 */
@EnabledIf("com.tradegene.api_gateway.support.PostgresTestContainer#isDockerAvailable")
@ExtendWith(OutputCaptureExtension.class)
class RouteSyncTest {

    private static final Duration LIMIT = Duration.ofSeconds(40);

    // 신호로 반영되기까지의 제한
    private static final Duration SIGNAL_LIMIT = Duration.ofSeconds(5);

    // 주기 30초 + 적재 제한 시간 15초 + 여유
    private static final Duration SCHEDULE_LIMIT = Duration.ofSeconds(50);

    // JVM이 Error를 만들 때마다 남기는 JFR 이벤트 (라이브러리가 잡아 버려도 남음)
    private static final String JAVA_ERROR = "jdk.JavaErrorThrow";

    private static final List<Instance> SIGNAL_ONLY = new ArrayList<>();

    private static final List<Instance> SCHEDULED = new ArrayList<>();

    private static MockDownstreamServer downstream;

    private static Recording recording;

    @TempDir
    private static Path tempDir;

    @TestConfiguration
    static class Config {

        @Bean
        MockServiceAddressFilter mockServiceAddressFilter() {
            return new MockServiceAddressFilter().service("bond-order", downstream.port()).service("rule", downstream.port());
        }
    }

    /** 게이트웨이 1대 */
    private static final class Instance {

        private final ConfigurableApplicationContext context;

        private final WebTestClient client;

        private Instance(boolean scheduled) {
            context = new SpringApplicationBuilder(ApiGatewayApplication.class, Config.class)
                    .initializers(initialized -> {
                        if (!scheduled) {
                            initialized.addBeanFactoryPostProcessor(
                                    factory -> ((BeanDefinitionRegistry) factory).removeBeanDefinition("routeSchedulerImpl"));
                        }
                    })
                    .run("--server.port=0", "--gateway.route.source=database", "--gateway.admin.enabled=true",
                            "--gateway.database.url=" + PostgresTestContainer.url(),
                            "--gateway.database.username=" + PostgresTestContainer.APP_ROLE,
                            "--gateway.database.password=" + PostgresTestContainer.APP_PASSWORD,
                            "--spring.data.redis.host=127.0.0.1", "--spring.data.redis.port=" + RedisTestContainer.port());
            client = WebTestClient.bindToServer()
                    .baseUrl("http://127.0.0.1:" + context.getEnvironment().getProperty("local.server.port"))
                    .responseTimeout(LIMIT).defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TestJwtTokens.validToken()).build();
        }

        private int call(String path) {
            return client.get().uri(path).exchange().expectBody().returnResult().getStatus().value();
        }

        private EntityExchangeResult<byte[]> post(String action, Map<String, Object> body) {
            return client.post().uri("/api/api/" + action).bodyValue(body)
                    .exchange().expectStatus().isOk().expectBody().returnResult();
        }

        private EntityExchangeResult<byte[]> registerRule() {
            return post("register", Map.of("api_identification", "API0000002", "api_name", "테스트", "http_method", "ALL",
                    "request_path", "/app/rule/**", "service_name", "rule"));
        }

        private void reload() {
            context.getBean(RouteUseCase.class).reload().block(LIMIT);
        }

        private int count(String metric, String result) {
            Counter counter = context.getBean(MeterRegistry.class).find(metric).tag("result", result).counter();
            return counter == null ? 0 : (int) counter.count();
        }

        private int connectFailures() {
            Counter counter = context.getBean(MeterRegistry.class).find("api-gateway.redis-failure").tag("operation", "connect").counter();
            return counter == null ? 0 : (int) counter.count();
        }

        private int reloads() {
            return count("api-gateway.route-reload", "success");
        }
    }

    @BeforeAll
    static void start() {
        recording = new Recording();
        recording.enable(JAVA_ERROR).withStackTrace();
        recording.start();
        PostgresTestContainer.start();
        RedisTestContainer.start();
        downstream = MockDownstreamServer.start().stub("/api/x", Stub.status(200));
        resetTable();
        for (int i = 0; i < 2; i++) {
            SIGNAL_ONLY.add(new Instance(false));
            SCHEDULED.add(new Instance(true));
        }
    }

    @AfterAll
    static void stop() throws IOException {
        SIGNAL_ONLY.forEach(instance -> instance.context.close());
        SCHEDULED.forEach(instance -> instance.context.close());
        downstream.stop();

        Path file = tempDir.resolve("errors.jfr");
        recording.stop();
        recording.dump(file);
        recording.close();
        assertThat(RecordingFile.readAllEvents(file).stream()
                .filter(event -> JAVA_ERROR.equals(event.getEventType().getName()))
                .filter(event -> BlockingOperationError.class.getName().equals(event.getClass("thrownClass").getName())))
                .as("이벤트 루프에서 막힌 호출").isEmpty();
    }

    /** 모든 인스턴스가 bond-order 한 행만 갖고, 신호가 오가는 상태에서 시작함 */
    @BeforeEach
    void reset() {
        resetTable();
        for (Instance instance : all()) {
            await().atMost(LIMIT).ignoreExceptions().until(() -> {
                instance.reload();
                return instance.call("/app/rule/api/x") == 404;
            });
        }
        awaitSignal(SIGNAL_ONLY.get(1));
        awaitSignal(SCHEDULED.get(1));
    }

    private static void resetTable() {
        PostgresTestContainer.executeAsOwner("TRUNCATE tagw.apis; INSERT INTO tagw.apis (api_identification, api_name, http_method,"
                + " request_path, service_name, cancel_yn) VALUES ('API0000001', '채권 주문', 'ALL', '/app/bond-order/**', 'bond-order', 'N');");
    }

    private static List<Instance> all() {
        return List.of(SIGNAL_ONLY.get(0), SIGNAL_ONLY.get(1), SCHEDULED.get(0), SCHEDULED.get(1));
    }

    /** 신호를 보내면 다시 적재할 때까지 기다림 (끊긴 연결은 시간을 두고 다시 맺어짐) */
    private static void awaitSignal(Instance instance) {
        await().atMost(LIMIT).pollInterval(Duration.ofMillis(300)).until(() -> {
            int before = instance.reloads();
            RedisTestContainer.execute("PUBLISH", "api-gateway-route.reload.main", "{}");
            Thread.sleep(200);
            return instance.reloads() > before;
        });
    }

    private static void insertRule() {
        PostgresTestContainer.executeAsOwner("INSERT INTO tagw.apis (api_identification, api_name, http_method, request_path,"
                + " service_name, cancel_yn) VALUES ('API0000002', '룰', 'ALL', '/app/rule/**', 'rule', 'N');");
    }

    private static void awaitStatus(Instance instance, int status, Duration limit) {
        await().atMost(limit).pollInterval(Duration.ofMillis(20)).until(() -> instance.call("/app/rule/api/x") == status);
    }

    @Test
    @DisplayName("SYNC-001 주기를 꺼도 한 대에서 등록, 취소하면 다른 대가 신호로 5초 안에 200, 404")
    void 신호로_반영() {
        Instance first = SIGNAL_ONLY.get(0);
        Instance second = SIGNAL_ONLY.get(1);

        int published = first.count("api-gateway.route-signal", "success");
        first.registerRule();
        assertThat(first.call("/app/rule/api/x")).isEqualTo(200);
        awaitStatus(second, 200, SIGNAL_LIMIT);

        String id = PostgresTestContainer.executeAsOwner("SELECT id FROM tagw.apis WHERE service_name = 'rule';");
        first.post("cancel", Map.of("api_id", Long.parseLong(id)));
        assertThat(first.call("/app/rule/api/x")).isEqualTo(404);
        awaitStatus(second, 404, SIGNAL_LIMIT);
        assertThat(first.count("api-gateway.route-signal", "success")).isEqualTo(published + 2);
    }

    @Test
    @DisplayName("신호를 주고받은 뒤 /metrics/prometheus에 라우트 신호와 적재 횟수가 있고, Redis 주소가 붙는 라이브러리 지표는 없음")
    void 지표에_Redis_주소_없음() {
        String body = new String(SIGNAL_ONLY.get(1).client.get().uri("/metrics/prometheus").exchange()
                .expectStatus().isOk().expectBody().returnResult().getResponseBody(), StandardCharsets.UTF_8);

        assertThat(body).contains("api_gateway_route_reload_total").doesNotContain("lettuce_", "remote=");
    }

    @Test
    @DisplayName("SYNC-002 신호 없이 DB에 직접 넣은 행도 다음 주기 뒤 두 대 모두 200")
    void 주기로_반영() {
        insertRule();

        awaitStatus(SCHEDULED.get(0), 200, SCHEDULE_LIMIT);
        awaitStatus(SCHEDULED.get(1), 200, SCHEDULE_LIMIT);
        // 주기를 끈 쪽은 그대로 → 위 반영이 신호 때문이 아님
        assertThat(SIGNAL_ONLY.get(1).call("/app/rule/api/x")).isEqualTo(404);
    }

    @ParameterizedTest(name = "접속 거절={0}")
    @DisplayName("SYNC-003 Redis가 꺼지거나 응답하지 않아도 관리 API는 200이고 1초 넘게 늦어지지 않으며 WARN 1줄과 지표 +1. 다른 대는 주기로 반영되고, Redis가 돌아오면 신호가 다시 옴")
    @ValueSource(booleans = {true, false})
    void Redis_장애(boolean refused, CapturedOutput output) throws InterruptedException {
        Instance first = SIGNAL_ONLY.get(0);
        Instance second = SIGNAL_ONLY.get(1);
        long started = System.nanoTime();
        first.registerRule();
        Duration normal = Duration.ofNanos(System.nanoTime() - started);
        awaitStatus(second, 200, SIGNAL_LIMIT);
        resetTable();
        first.reload();
        second.reload();
        assertThat(second.call("/app/rule/api/x")).isEqualTo(404);
        int failures = first.count("api-gateway.route-signal", "failure");
        int reloads;

        if (refused) {
            RedisTestContainer.shutDown();
        } else {
            RedisTestContainer.pause();
        }
        try {
            started = System.nanoTime();
            EntityExchangeResult<byte[]> result = first.registerRule();
            Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

            assertThat(elapsed.minus(normal)).isLessThan(Duration.ofSeconds(1));
            assertThat(first.call("/app/rule/api/x")).isEqualTo(200);
            assertThat(first.count("api-gateway.route-signal", "failure")).isEqualTo(failures + 1);
            String traceId = result.getResponseHeaders().getFirst("trace_id");
            assertThat(traceId).isNotBlank();
            List<String> warnings = output.getAll().lines()
                    .filter(line -> line.contains("라우트 신호 발행 실패") && line.contains("[" + traceId + "]")).toList();
            assertThat(warnings).singleElement().asString().contains("[WARN]").containsPattern("오류=\\w+$");
            if (refused) {
                // 끊긴 연결을 다시 맺지 못하는 것은 인스턴스마다 한 줄, 횟수는 지표로 남음
                await().atMost(LIMIT).until(() -> all().stream().allMatch(instance -> instance.connectFailures() > 0));
                // 같은 JVM에 남아 있는 다른 컨텍스트의 줄도 섞이므로, 연결 빈마다 다른 스레드 번호로 나눠 셈
                List<String> lines = output.getAll().lines().filter(line -> line.contains("Redis 연결 실패")).toList();
                assertThat(lines).hasSizeGreaterThanOrEqualTo(all().size())
                        .allMatch(line -> line.contains("[WARN]") && line.matches(".*오류=\\w+$"));
                assertThat(lines.stream().map(line -> line.replaceAll(".*\\[lettuce-\\D+-(\\d+)-.*", "$1"))).doesNotHaveDuplicates();
            }

            // 신호가 없었으므로 다른 대는 이전 목록으로 전달하다가 주기에 부르는 메서드로 맞춰짐 (실제 주기가 도는 것은 SYNC-002)
            assertThat(second.call("/app/rule/api/x")).isEqualTo(404);
            assertThat(second.call("/app/bond-order/api/x")).isEqualTo(200);
            new RouteSchedulerImpl(second.context.getBean(RouteUseCase.class)).reloadRoute().block(LIMIT);
            assertThat(second.call("/app/rule/api/x")).isEqualTo(200);
            reloads = second.reloads();
        } finally {
            if (refused) {
                RedisTestContainer.restore();
            } else {
                RedisTestContainer.resume();
            }
        }

        if (refused) {
            // 끊겼던 연결이 다시 구독되면 놓친 신호 대신 한 번 적재함
            await().atMost(LIMIT).pollInterval(Duration.ofMillis(20)).until(() -> second.reloads() > reloads);
            Thread.sleep(1000);
            assertThat(second.reloads()).isEqualTo(reloads + 1);
        }
        resetTable();
        awaitSignal(second);
        assertThat(second.call("/app/rule/api/x")).isEqualTo(404);
        // 보내는 쪽의 연결도 돌아옴
        int published = first.count("api-gateway.route-signal", "success");
        await().atMost(LIMIT).until(() -> {
            first.context.getBean(RouteUseCase.class).reloadAll().block(LIMIT);
            return first.count("api-gateway.route-signal", "success") > published;
        });
        first.registerRule();
        awaitStatus(second, 200, SIGNAL_LIMIT);
        assertThat(output.getAll().lines().filter(line -> line.contains(":" + RedisTestContainer.port())))
                .as("Redis 주소가 나온 로그").isEmpty();
    }

    @Test
    @DisplayName("SYNC-004 DB가 멎은 채 주기가 지나도 이전 목록으로 200, 준비 상태 UP, ERROR 로그. DB가 돌아오면 재시작 없이 반영됨")
    void DB_장애(CapturedOutput output) {
        Instance instance = SCHEDULED.get(0);
        int failures = instance.count("api-gateway.route-reload", "failure");
        PostgresTestContainer.pause();
        try {
            await().atMost(SCHEDULE_LIMIT).until(() -> instance.count("api-gateway.route-reload", "failure") > failures);

            assertThat(instance.call("/app/bond-order/api/x")).isEqualTo(200);
            assertThat(instance.call("/metrics/health/readiness")).isEqualTo(200);
            assertThat(output.getAll().lines().filter(line -> line.contains("라우트 적재 실패"))).isNotEmpty()
                    .allMatch(line -> line.contains("[ERROR]"));
        } finally {
            PostgresTestContainer.resume();
        }

        insertRule();
        awaitStatus(instance, 200, SCHEDULE_LIMIT);
    }

    @Test
    @DisplayName("신호와 주기가 한꺼번에 여러 번 겹쳐도 마지막 변경이 남음")
    void 신호와_주기의_겹침() {
        Instance second = SCHEDULED.get(1);
        RouteSchedulerImpl scheduler = second.context.getBean(RouteSchedulerImpl.class);
        for (int i = 0; i < 5; i++) {
            scheduler.reloadRoute().subscribe();
            RedisTestContainer.execute("PUBLISH", "api-gateway-route.reload.main", "{}");
            scheduler.reloadRoute().subscribe();
        }
        SCHEDULED.get(0).registerRule();
        scheduler.reloadRoute().subscribe();

        awaitStatus(second, 200, SIGNAL_LIMIT);
        second.reload();
        assertThat(second.call("/app/rule/api/x")).isEqualTo(200);
    }
}
