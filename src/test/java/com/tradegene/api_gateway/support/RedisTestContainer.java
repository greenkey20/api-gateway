package com.tradegene.api_gateway.support;

import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;

/**
 * 테스트용 Redis (Testcontainers). 한 번 띄워 같은 JVM의 테스트가 함께 씀. 컨테이너는 JVM이 끝나면 Testcontainers(ryuk)가 지움.
 * 포트는 비어 있는 것을 하나 골라 고정함: Docker가 고르게 두면 껐다 켤 때 포트가 바뀌어 다시 접속되는지 볼 수 없음.
 */
public final class RedisTestContainer {

    private static final String IMAGE = "redis:7-alpine";

    private static final String HOST = "127.0.0.1";

    private static final int REDIS_PORT = 6379;

    private static final Duration START_LIMIT = Duration.ofSeconds(20);

    private static final GenericContainer<?> CONTAINER = new GenericContainer<>(IMAGE)
            .withExposedPorts(REDIS_PORT)
            // 포트를 고른 뒤 다른 프로그램이 먼저 쓰면 다시 고름 (시도할 때마다 아래가 다시 불림)
            .withStartupAttempts(3)
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIpAndPort(HOST, _freePort()), ExposedPort.tcp(REDIS_PORT))));

    private RedisTestContainer() {
    }

    /** @EnabledIf용: Docker가 없는 환경(업무 PC의 Windows Gradle)에서는 Redis 테스트를 건너뜀. */
    public static boolean isDockerAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    /** 컨테이너를 띄우고(처음 한 번) 접속 정보를 게이트웨이 설정으로 넣음. */
    public static void register(DynamicPropertyRegistry registry) {
        start();
        registry.add("spring.data.redis.host", () -> HOST);
        registry.add("spring.data.redis.port", RedisTestContainer::port);
    }

    public static synchronized void start() {
        CONTAINER.start();
    }

    public static int port() {
        return CONTAINER.getMappedPort(REDIS_PORT);
    }

    /** Redis가 연결은 유지한 채 응답하지 않게 함. 반드시 resume()으로 되돌림 (같은 JVM의 테스트가 함께 씀). */
    public static void pause() {
        _docker().pauseContainerCmd(CONTAINER.getContainerId()).exec();
    }

    public static void resume() {
        _docker().unpauseContainerCmd(CONTAINER.getContainerId()).exec();
    }

    /** Redis를 꺼서 있던 연결이 끊기고 새 접속이 거절되게 함. 반드시 restore()로 되돌림. */
    public static void shutDown() {
        _docker().killContainerCmd(CONTAINER.getContainerId()).exec();
        await().atMost(START_LIMIT).until(() -> !CONTAINER.isRunning());
    }

    /** 같은 포트로 다시 켜고 명령을 받을 때까지 기다림. */
    public static void restore() {
        _docker().startContainerCmd(CONTAINER.getContainerId()).exec();
        await().atMost(START_LIMIT).ignoreExceptions().until(() -> "PONG".equals(execute("PING")));
    }

    /** 컨테이너 안에서 redis-cli로 명령을 실행하고 결과를 돌려줌. 실패하면 예외. */
    public static String execute(String... command) {
        String[] line = new String[command.length + 1];
        line[0] = "redis-cli";
        System.arraycopy(command, 0, line, 1, command.length);
        try {
            ExecResult result = CONTAINER.execInContainer(line);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("Redis 명령 실행 실패: " + result.getStderr());
            }
            return result.getStdout().trim();
        } catch (IOException e) {
            throw new IllegalStateException("Redis 명령을 실행하지 못함", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Redis 명령 실행 중 중단됨", e);
        }
    }

    private static DockerClient _docker() {
        return DockerClientFactory.instance().client();
    }

    private static int _freePort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName(HOST))) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
