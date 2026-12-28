package com.tradegene.api_gateway.commandservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import com.tradegene.api_gateway.support.LoopbackOnlyConnectionFactoryConfiguration;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.PoolMetrics;

/**
 * DB 설정 테스트: 실제 설정 파일(src/main의 application.properties)에 환경 변수 값을 바꿔 넣어, 정상 주소의 해석과
 * 잘못된 값의 기동 실패를 확인함. 실패 예외(원인 예외 포함) 문구에 비밀번호 값이 없어야 하고,
 * 주소와 사용자 값은 값 안의 ${…}를 풀지 못한 경우에만 나올 수 있음 (Spring의 기본 문구).
 * DB에는 접속하지 않음 (연결은 처음 쓸 때 맺음).
 */
class DatabaseConfigTest {

    private static final String HOST = "db-host-for-test";

    private static final String DATABASE = "db-name-for-test";

    private static final String USER = "db-user-for-test";

    private static final String PASSWORD = "db-password-for-test";

    private static final String URL = "jdbc:postgresql://" + HOST + ":15432/" + DATABASE;

    private static final Map<String, String> PROPERTY_BY_ENV = Map.of(
            "DB_URL", "gateway.database.url",
            "DB_USER", "gateway.database.username",
            "DB_PASSWORD", "gateway.database.password");

    /* ===== 보조 ===== */

    private static Map<String, Object> validEnv() {
        return new HashMap<>(Map.of("DB_URL", URL, "DB_USER", USER, "DB_PASSWORD", PASSWORD));
    }

    private static Properties mainProperties() throws IOException {
        // 테스트용 설정은 config/ 아래에 있어 이 이름은 src/main의 파일을 가리킴
        return PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
    }

    /** 실제 설정 파일 + 환경 변수 대신 넣는 값. 테스트를 돌리는 PC의 환경 변수는 보지 않음. */
    private static ApplicationContextRunner runner(Map<String, Object> env) throws IOException {
        Properties mainProperties = mainProperties();
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withUserConfiguration(DatabaseConfig.class)
                .withInitializer(context -> {
                    context.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance());
                    MutablePropertySources sources = context.getEnvironment().getPropertySources();
                    sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    sources.addFirst(new MapPropertySource("test-env", env));
                    sources.addLast(new PropertiesPropertySource("main-application-properties", mainProperties));
                });
    }

    private static String messages(Throwable failure) {
        List<String> messages = new ArrayList<>();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            messages.add(String.valueOf(current.getMessage()));
            for (Throwable suppressed : current.getSuppressed()) {
                messages.add(messages(suppressed));
            }
        }
        return String.join("\n", messages);
    }

    /** 기동 실패, 문구에 설정 이름은 있고 값은 없음. */
    private static void assertStartupFailure(Map<String, Object> env, String property) throws IOException {
        runner(env).run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure()))
                    .contains(property)
                    .doesNotContain(HOST, DATABASE, USER, PASSWORD);
        });
    }

    /* ===== 정상 ===== */

    @Test
    @DisplayName("DB_URL에서 호스트·포트·DB 이름을 꺼내 연결 풀을 만들고, 기동할 때 연결을 맺지 않음")
    void 정상_주소_해석() throws IOException {
        runner(validEnv()).run(context -> {
            assertThat(context).hasNotFailed();
            ConnectionPool pool = context.getBean(ConnectionPool.class);
            PoolMetrics metrics = pool.getMetrics().orElseThrow();
            assertThat(metrics.getMaxAllocatedSize()).isEqualTo(5);
            assertThat(metrics.allocatedSize()).isZero();
            // 드라이버 설정은 toString으로만 볼 수 있음 (사용자와 비밀번호는 나오지 않음 → 실제 접속은 ApiStoreTest에서 확인)
            assertThat(pool.unwrap().toString())
                    .contains("host='" + HOST + "'", "port=15432", "database='" + DATABASE + "'",
                            "applicationName='api-gateway'", "connectTimeout=PT3S", "statement_timeout=5000")
                    .doesNotContain(PASSWORD);
        });
    }

    @Test
    @DisplayName("기본값: 최대 연결 5개, 연결 얻기 3초, 접속 3초, SQL 5초, DB 헬스 끔, SQL 초기화 끔")
    void 기본_설정_값() throws IOException {
        Properties properties = mainProperties();

        assertThat(properties)
                .containsEntry("gateway.database.pool.max-size", "5")
                .containsEntry("gateway.database.pool.max-acquire-time", "3s")
                .containsEntry("gateway.database.connect-timeout", "3s")
                .containsEntry("gateway.database.statement-timeout", "5s")
                .containsEntry("management.health.r2dbc.enabled", "false")
                .containsEntry("spring.sql.init.mode", "never");
    }

    /* ===== 값 없음 ===== */

    static Stream<Arguments> missingValues() {
        return PROPERTY_BY_ENV.keySet().stream()
                .flatMap(name -> Stream.of(Arguments.of(name, null), Arguments.of(name, ""), Arguments.of(name, "   ")));
    }

    @ParameterizedTest(name = "{0}=\"{1}\"")
    @DisplayName("DB_URL·DB_USER·DB_PASSWORD 중 하나라도 없거나 비면 기동 실패")
    @MethodSource("missingValues")
    void 환경_변수_없음_기동_실패(String name, String value) throws IOException {
        Map<String, Object> env = validEnv();
        env.remove(name);
        if (value != null) {
            env.put(name, value);
        }

        assertStartupFailure(env, PROPERTY_BY_ENV.get(name));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("값 안의 ${…}를 풀지 못하면 기동 실패, 예외 문구에 비밀번호가 없음")
    @ValueSource(strings = {"DB_URL", "DB_USER", "DB_PASSWORD"})
    void 값_안의_자리표시자_실패(String name) throws IOException {
        Map<String, Object> env = validEnv();
        env.put(name, env.get(name) + "${not-defined}");

        runner(env).run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure())).contains(PROPERTY_BY_ENV.get(name)).doesNotContain(PASSWORD);
        });
    }

    /* ===== 주소 형식 ===== */

    @ParameterizedTest(name = "{0}")
    @DisplayName("DB_URL이 jdbc:postgresql://<호스트>:<포트>/<DB> 모양이 아니면 기동 실패")
    @ValueSource(strings = {
            // 접두어
            "postgresql://db-host-for-test:5432/db-name-for-test",
            "r2dbc:postgresql://db-host-for-test:5432/db-name-for-test",
            "jdbc:mysql://db-host-for-test:5432/db-name-for-test",
            "JDBC:POSTGRESQL://db-host-for-test:5432/db-name-for-test",
            " jdbc:postgresql://db-host-for-test:5432/db-name-for-test",
            // 호스트·포트·DB 이름 누락
            "jdbc:postgresql:db-name-for-test",
            "jdbc:postgresql://:5432/db-name-for-test",
            "jdbc:postgresql://db-host-for-test/db-name-for-test",
            "jdbc:postgresql://db-host-for-test:/db-name-for-test",
            "jdbc:postgresql://db-host-for-test:5432",
            "jdbc:postgresql://db-host-for-test:5432/",
            // 포트 범위
            "jdbc:postgresql://db-host-for-test:0/db-name-for-test",
            "jdbc:postgresql://db-host-for-test:65536/db-name-for-test",
            "jdbc:postgresql://db-host-for-test:99999999999/db-name-for-test",
            "jdbc:postgresql://db-host-for-test:-1/db-name-for-test",
            "jdbc:postgresql://db-host-for-test:port/db-name-for-test",
            // 호스트 여러 개, 사용자 정보
            "jdbc:postgresql://db-host-for-test:5432,db-host-for-test2:5432/db-name-for-test",
            "jdbc:postgresql://db-user-for-test:db-password-for-test@db-host-for-test:5432/db-name-for-test",
            // 파라미터, 퍼센트 인코딩, 그 밖
            "jdbc:postgresql://db-host-for-test:5432/db-name-for-test?",
            "jdbc:postgresql://db-host-for-test:5432/db-name-for-test?currentSchema=trg",
            "jdbc:postgresql://db-host-for-test:5432/db-name-for-test?user=db-user-for-test&password=db-password-for-test",
            "jdbc:postgresql://db-host-for-test:5432/db-name-for-test%20",
            "jdbc:postgresql://db%2Dhost-for-test:5432/db-name-for-test",
            "jdbc:postgresql://db-host-for-test:5432/db-name-for-test/x",
            "jdbc:postgresql://db-host-for-test:5432/db-name-for-test ",
            "jdbc:postgresql://db-host-for-test:5432/db-name-for-test\n"
    })
    void 주소_형식_오류_기동_실패(String url) throws IOException {
        Map<String, Object> env = validEnv();
        env.put("DB_URL", url);

        assertStartupFailure(env, "gateway.database.url");
    }

    @ParameterizedTest(name = "포트 {0}")
    @DisplayName("포트 범위의 양 끝(1, 65535)은 받음")
    @ValueSource(strings = {"1", "65535"})
    void 포트_경계(String port) throws IOException {
        Map<String, Object> env = validEnv();
        env.put("DB_URL", "jdbc:postgresql://" + HOST + ":" + port + "/" + DATABASE);

        runner(env).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ConnectionPool.class).unwrap().toString()).contains("port=" + port);
        });
    }

    /* ===== 제한 값 ===== */

    @ParameterizedTest(name = "{0}={1}")
    @DisplayName("최대 연결 수와 제한 시간이 0 이하면 기동 실패 (제한 없음으로 풀리지 않게 함)")
    @CsvSource({
            "gateway.database.pool.max-size, 0",
            "gateway.database.pool.max-acquire-time, 0s",
            "gateway.database.pool.max-acquire-time, -1s",
            "gateway.database.connect-timeout, 0s",
            "gateway.database.statement-timeout, 0s"
    })
    void 제한_값_기동_실패(String property, String value) throws IOException {
        Map<String, Object> env = validEnv();
        env.put(property, value);

        assertStartupFailure(env, property);
    }

    @Test
    @DisplayName("연결은 받고 응답하지 않는 DB: 제한 시간 뒤 오류가 나고, 답 없는 접속이 풀의 자리를 차지한 채라 다시 불러도 연결이 늘지 않음")
    void 응답하지_않는_DB() throws IOException {
        // accept하지 않아도 운영체제가 TCP 연결은 받음
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            Map<String, Object> env = validEnv();
            env.put("DB_URL", "jdbc:postgresql://127.0.0.1:" + silent.getLocalPort() + "/" + DATABASE);
            env.put("gateway.database.pool.max-size", "1");
            env.put("gateway.database.pool.max-acquire-time", "300ms");
            env.put("gateway.database.connect-timeout", "500ms");

            runner(env).run(context -> {
                ConnectionPool pool = context.getBean(ConnectionPool.class);

                PoolMetrics metrics = pool.getMetrics().orElseThrow();
                for (int i = 0; i < 2; i++) {
                    assertThatThrownBy(() -> pool.create().block(Duration.ofSeconds(5)))
                            .hasStackTraceContaining("Connection acquisition timed out");
                    await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(metrics.pendingAcquireSize()).isZero());
                }
                // 접속 제한 시간(500ms)이 지난 뒤에도 자리가 비지 않음
                await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).until(() -> metrics.allocatedSize() == 1);
            });
        }
    }

    /* ===== 테스트용 외부 연결 차단기 ===== */

    @Test
    @DisplayName("테스트 컨텍스트에서 127.0.0.1이 아닌 DB 주소는 차단기가 막고, 127.0.0.1은 통과함")
    void 외부_DB_주소_차단() throws IOException {
        AutoConfigurations guard = AutoConfigurations.of(LoopbackOnlyConnectionFactoryConfiguration.class);
        for (String host : List.of(HOST, "localhost", "192.0.2.1")) {
            Map<String, Object> env = validEnv();
            env.put("DB_URL", "jdbc:postgresql://" + host + ":5432/" + DATABASE);
            runner(env).withConfiguration(guard).run(context -> {
                assertThat(context).hasFailed();
                assertThat(messages(context.getStartupFailure())).contains("127.0.0.1 밖 DB 주소 차단").doesNotContain(host);
            });
        }

        Map<String, Object> env = validEnv();
        env.put("DB_URL", "jdbc:postgresql://127.0.0.1:5432/" + DATABASE);
        runner(env).withConfiguration(guard).run(context -> assertThat(context).hasNotFailed());
    }
}
