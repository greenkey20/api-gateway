package com.tradegene.api_gateway.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.Transferable;

/**
 * 테스트용 PostgreSQL (Testcontainers). 개발 DB와 같은 버전을 임의 포트로 한 번 띄워 같은 JVM의 테스트가 함께 씀.
 * 컨테이너는 JVM이 끝나면 Testcontainers(ryuk)가 지움.
 * 표는 개발 DB에 적용한 SQL(docs/proposals/api_gateway_schema_draft.sql)을 그대로 실행해 만들고,
 * 앱은 그 SQL이 권한을 준 계정(SELECT·INSERT·UPDATE만 있음)으로 접속함.
 */
public final class PostgresTestContainer {

    private static final String IMAGE = "postgres:18.3-alpine";

    private static final Path DDL = Path.of("docs/proposals/api_gateway_schema_draft.sql");

    public static final String APP_ROLE = "gateway_app";

    public static final String APP_PASSWORD = "test-only-gateway-app";

    private static final PostgreSQLContainer<?> CONTAINER = new PostgreSQLContainer<>(IMAGE).withDatabaseName("tradegene");

    private static boolean prepared;

    private PostgresTestContainer() {
    }

    /** @EnabledIf용: Docker가 없는 환경(업무 PC의 Windows Gradle)에서는 DB 테스트를 건너뜀. */
    public static boolean isDockerAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    /** 컨테이너를 띄우고(처음 한 번) 앱 접속 정보를 게이트웨이 설정으로 넣음. */
    public static void register(DynamicPropertyRegistry registry) {
        start();
        registry.add("gateway.database.url", PostgresTestContainer::url);
        registry.add("gateway.database.username", () -> APP_ROLE);
        registry.add("gateway.database.password", () -> APP_PASSWORD);
    }

    public static synchronized void start() {
        if (prepared) {
            return;
        }
        CONTAINER.start();
        executeAsOwner("CREATE ROLE " + APP_ROLE + " LOGIN PASSWORD '" + APP_PASSWORD + "';");
        applyDdl();
        prepared = true;
    }

    /** 기존 서비스의 DB_URL과 같은 모양. 외부 연결 감시가 이름을 허용하지 않으므로 127.0.0.1로 씀. */
    public static String url() {
        return "jdbc:postgresql://127.0.0.1:" + CONTAINER.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/"
                + CONTAINER.getDatabaseName();
    }

    /** DB가 연결은 유지한 채 응답하지 않게 함. 반드시 resume()으로 되돌림 (같은 JVM의 테스트가 함께 씀). */
    public static void pause() {
        DockerClientFactory.instance().client().pauseContainerCmd(CONTAINER.getContainerId()).exec();
    }

    public static void resume() {
        DockerClientFactory.instance().client().unpauseContainerCmd(CONTAINER.getContainerId()).exec();
    }

    /** 개발 DB에 적용한 SQL을 실행함 (IF NOT EXISTS라 다시 실행해도 됨). */
    public static void applyDdl() {
        try {
            executeAsOwner(Files.readString(DDL, StandardCharsets.UTF_8).replace("<APP_ROLE>", APP_ROLE));
        } catch (IOException e) {
            throw new IllegalStateException("DDL 파일을 읽지 못함: " + DDL, e);
        }
    }

    /** 표 주인 계정으로 SQL을 실행하고 결과를 돌려줌 (psql, 머리글 없음). 실패하면 예외. */
    public static String executeAsOwner(String sql) {
        String file = "/tmp/run.sql";
        CONTAINER.copyFileToContainer(Transferable.of(sql), file);
        try {
            ExecResult result = CONTAINER.execInContainer("psql", "-v", "ON_ERROR_STOP=1", "-At", "-q",
                    "-U", CONTAINER.getUsername(), "-d", CONTAINER.getDatabaseName(), "-f", file);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("SQL 실행 실패: " + result.getStderr());
            }
            return result.getStdout().trim();
        } catch (IOException e) {
            throw new IllegalStateException("SQL을 실행하지 못함", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("SQL 실행 중 중단됨", e);
        }
    }
}
