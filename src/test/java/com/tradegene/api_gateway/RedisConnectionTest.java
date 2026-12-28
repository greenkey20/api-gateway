package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.SubscriptionListener;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.ReactiveRedisMessageListenerContainer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.tradegene.api_gateway.commandservice.infrastructure.config.RedisConfig;
import com.tradegene.api_gateway.support.LoopbackOnlyRedisConfiguration;
import com.tradegene.api_gateway.support.RedisTestContainer;

import io.lettuce.core.RedisCommandTimeoutException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;
import reactor.blockhound.BlockingOperationError;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

/**
 * Redis 발행과 구독, 끊김과 재접속 (실제 Redis, Docker가 없으면 건너뜀). 게이트웨이가 쓰는 자동 설정 빈과 RedisConfig를 그대로 씀.
 * 라이브러리가 오류를 삼켜도 놓치지 않게, 테스트마다 JVM이 만든 BlockingOperationError를 JFR 이벤트로 모두 세어 0건인지 확인함.
 * 연결이 없으면 첫 명령과 구독이 스레드를 붙잡으므로(LettuceConnectionFactory) boundedElastic에서 시작함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIf("com.tradegene.api_gateway.support.RedisTestContainer#isDockerAvailable")
class RedisConnectionTest {

    private static final Duration LIMIT = Duration.ofSeconds(20);

    // spring.data.redis.timeout
    private static final Duration COMMAND_TIMEOUT = Duration.ofMillis(500);

    private static final String CHANNEL = "redis-connection-test";

    // JVM이 Error를 만들 때마다 남기는 JFR 이벤트 (누가 잡아 버려도 남음)
    private static final String JAVA_ERROR = "jdk.JavaErrorThrow";

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    @Autowired
    private ReactiveRedisConnectionFactory connectionFactory;

    @TempDir
    private Path tempDir;

    private Recording recording;

    // 일부러 블로킹하는 테스트만 바꿈
    private int expectedBlockingErrors;

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        RedisTestContainer.register(registry);
    }

    @BeforeEach
    void 준비() {
        // 앞 테스트가 끊은 연결이 다시 맺어진 상태에서 시작함
        _awaitPublish(redisTemplate);
        recording = new Recording();
        recording.enable(JAVA_ERROR).withStackTrace();
        recording.start();
    }

    @AfterEach
    void 블로킹_검출_수() throws IOException {
        Path file = tempDir.resolve("errors.jfr");
        recording.stop();
        recording.dump(file);
        recording.close();

        List<RecordedEvent> blocking = RecordingFile.readAllEvents(file).stream()
                .filter(event -> JAVA_ERROR.equals(event.getEventType().getName()))
                .filter(event -> BlockingOperationError.class.getName().equals(event.getClass("thrownClass").getName()))
                .toList();
        assertThat(blocking).hasSize(expectedBlockingErrors);
    }

    /** 구독 하나의 기록: 받은 신호, 시도한 횟수, 구독이 확인된 횟수와 그때의 스레드, 오류. */
    private static final class Subscriber implements SubscriptionListener {

        private final Queue<String> messages = new ConcurrentLinkedQueue<>();

        private final Queue<String> subscribedThreads = new ConcurrentLinkedQueue<>();

        private final Queue<Throwable> errors = new ConcurrentLinkedQueue<>();

        private final AtomicInteger attempts = new AtomicInteger();

        private Disposable disposable;

        @Override
        public void onChannelSubscribed(byte[] channel, long count) {
            assertThat(new String(channel, StandardCharsets.UTF_8)).isEqualTo(CHANNEL);
            subscribedThreads.add(Thread.currentThread().getName());
        }

        /** 컨테이너는 만들 때 접속하고, 한 번 접속에 실패한 컨테이너는 그 실패를 기억하므로 구독할 때마다 새로 만듦. 실패하면 100ms 뒤 다시 함. */
        private Subscriber start(ReactiveRedisConnectionFactory connectionFactory) {
            disposable = Flux.defer(() -> {
                        attempts.incrementAndGet();
                        return new ReactiveRedisMessageListenerContainer(connectionFactory).receive(List.of(ChannelTopic.of(CHANNEL)), this);
                    })
                    .subscribeOn(Schedulers.boundedElastic())
                    .doOnError(errors::add)
                    .retryWhen(Retry.fixedDelay(Long.MAX_VALUE, Duration.ofMillis(100)))
                    .subscribe(message -> messages.add(message.getMessage()));
            return this;
        }

        private void awaitSubscribed(int times) {
            await().atMost(LIMIT).pollInterval(Duration.ofMillis(20)).until(() -> subscribedThreads.size() >= times);
        }

        private void awaitMessages(String... expected) {
            await().atMost(LIMIT).pollInterval(Duration.ofMillis(20)).until(() -> messages.size() >= expected.length);
            assertThat(messages).containsExactly(expected);
        }

        private void stop() {
            disposable.dispose();
            // 구독을 거두는 명령까지 끝나야 다음 테스트가 앞 구독의 영향을 받지 않음
            await().atMost(LIMIT).until(() -> _subscriberCount() == 0);
        }
    }

    private static Mono<Long> _publish(ReactiveStringRedisTemplate template, String message) {
        return Mono.defer(() -> template.convertAndSend(CHANNEL, message)).subscribeOn(Schedulers.boundedElastic());
    }

    private static void _awaitPublish(ReactiveStringRedisTemplate template) {
        await().atMost(Duration.ofSeconds(40)).pollInterval(Duration.ofMillis(50)).ignoreExceptions()
                .until(() -> _publish(template, "ready").block(LIMIT) != null);
    }

    /** Redis가 세는 구독 수 (redis-cli 출력의 두 번째 줄). */
    private static int _subscriberCount() {
        return Integer.parseInt(RedisTestContainer.execute("PUBSUB", "NUMSUB", CHANNEL).split("\\R")[1].trim());
    }

    /** 아직 한 번도 접속하지 않은 연결 빈으로 시작하는 작은 컨텍스트. 설정 값은 게이트웨이와 같은 파일에서 읽음. */
    private static ApplicationContextRunner _newContext() {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(RedisAutoConfiguration.class, RedisReactiveAutoConfiguration.class,
                        LoopbackOnlyRedisConfiguration.class))
                .withUserConfiguration(RedisConfig.class)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues("spring.data.redis.port=" + RedisTestContainer.port());
    }

    private static Duration _elapsed(Runnable runnable) {
        long started = System.nanoTime();
        runnable.run();
        return Duration.ofNanos(System.nanoTime() - started);
    }

    @Test
    @DisplayName("발행한 신호를 구독한 쪽이 보낸 순서대로 한 번씩 받고, 구독 확인은 Lettuce 스레드에서 1번 불림")
    void 발행과_구독() {
        Subscriber subscriber = new Subscriber().start(connectionFactory);
        subscriber.awaitSubscribed(1);

        assertThat(_publish(redisTemplate, "1").block(LIMIT)).isEqualTo(1L);
        assertThat(_publish(redisTemplate, "2").block(LIMIT)).isEqualTo(1L);
        subscriber.awaitMessages("1", "2");

        assertThat(subscriber.subscribedThreads).hasSize(1).allMatch(name -> name.startsWith("lettuce-"));
        subscriber.stop();
    }

    @Test
    @DisplayName("Lettuce 스레드의 블로킹은 BlockHound가 검출하고, 누가 그 오류를 삼켜도 이 클래스의 확인에 잡힘")
    void 블로킹_검출_확인() {
        expectedBlockingErrors = 1;
        AtomicInteger swallowed = new AtomicInteger();
        SubscriptionListener blocking = new SubscriptionListener() {
            @Override
            public void onChannelSubscribed(byte[] channel, long count) {
                try {
                    Thread.sleep(1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (BlockingOperationError e) {
                    // 라이브러리가 오류를 삼키는 경우를 흉내 냄
                    swallowed.incrementAndGet();
                }
            }
        };

        Disposable disposable = Flux.defer(() -> new ReactiveRedisMessageListenerContainer(connectionFactory)
                        .receive(List.of(ChannelTopic.of(CHANNEL)), blocking))
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe();
        await().atMost(LIMIT).until(() -> swallowed.get() == 1);
        disposable.dispose();
        await().atMost(LIMIT).until(() -> _subscriberCount() == 0);
    }

    @Test
    @DisplayName("Redis가 꺼져 연결이 끊긴 동안 발행은 제한 시간을 기다리지 않고 바로 실패함")
    void 접속_거절_바로_실패() {
        RedisTestContainer.shutDown();
        try {
            // 끊긴 것을 게이트웨이가 알 때까지 기다림
            await().atMost(LIMIT).pollInterval(Duration.ofMillis(20)).until(() ->
                    String.valueOf(catchThrowable(() -> _publish(redisTemplate, "lost").block(LIMIT))).contains("Commands are rejected"));

            for (int i = 0; i < 5; i++) {
                Duration elapsed = _elapsed(() -> assertThat(catchThrowable(() -> _publish(redisTemplate, "lost").block(LIMIT)))
                        .hasStackTraceContaining("Currently not connected. Commands are rejected."));
                assertThat(elapsed).isLessThan(COMMAND_TIMEOUT.dividedBy(5));
            }
        } finally {
            RedisTestContainer.restore();
        }
    }

    @Test
    @DisplayName("Redis가 응답하지 않으면 발행은 명령 제한 시간(500ms) 뒤에 실패하고, 응답이 돌아오면 끊김 없이 신호를 다시 받음")
    void 응답_없음_제한_시간() {
        Subscriber subscriber = new Subscriber().start(connectionFactory);
        subscriber.awaitSubscribed(1);

        RedisTestContainer.pause();
        try {
            for (int i = 0; i < 3; i++) {
                Duration elapsed = _elapsed(() -> assertThat(catchThrowable(() -> _publish(redisTemplate, "late").block(LIMIT)))
                        .isInstanceOf(RedisCommandTimeoutException.class));
                assertThat(elapsed).isBetween(COMMAND_TIMEOUT.minusMillis(50), COMMAND_TIMEOUT.multipliedBy(3));
            }
        } finally {
            RedisTestContainer.resume();
        }

        _awaitPublish(redisTemplate);
        await().atMost(LIMIT).until(() -> subscriber.messages.contains("ready"));
        assertThat(subscriber.subscribedThreads).hasSize(1);
        assertThat(subscriber.errors).isEmpty();
        subscriber.stop();
    }

    @Test
    @DisplayName("연결이 끊겼다 돌아올 때마다 라이브러리가 다시 구독해 구독 확인이 1번씩 더 불리고, 신호를 한 번씩 받음")
    void 끊긴_뒤_다시_구독() {
        Subscriber subscriber = new Subscriber().start(connectionFactory);
        subscriber.awaitSubscribed(1);

        for (int outage = 1; outage <= 2; outage++) {
            RedisTestContainer.shutDown();
            RedisTestContainer.restore();
            subscriber.awaitSubscribed(outage + 1);

            // 신호는 게이트웨이의 연결을 쓰지 않고 redis-cli로 보냄 → 구독 쪽만 봄
            assertThat(RedisTestContainer.execute("PUBLISH", CHANNEL, "after-" + outage)).isEqualTo("1");
            subscriber.awaitMessages(outage == 1 ? new String[] {"after-1"} : new String[] {"after-1", "after-2"});
        }

        // 구독한 쪽은 끊긴 것을 모름: 오류도 재시도도 없음
        assertThat(subscriber.subscribedThreads).hasSize(3).allMatch(name -> name.startsWith("lettuce-"));
        assertThat(subscriber.attempts).hasValue(1);
        assertThat(subscriber.errors).isEmpty();
        subscriber.stop();
    }

    @Test
    @DisplayName("Redis가 꺼진 채 기동하면 컨텍스트는 뜨고 구독은 실패하며, Redis가 켜진 뒤 재시도로 구독됨")
    void 처음_구독_실패_뒤_재시도() {
        RedisTestContainer.shutDown();
        boolean[] restored = new boolean[1];
        try {
            _newContext().run(context -> {
                assertThat(context).hasNotFailed();
                ReactiveStringRedisTemplate template = context.getBean(ReactiveStringRedisTemplate.class);
                Subscriber subscriber = new Subscriber().start(context.getBean(ReactiveRedisConnectionFactory.class));
                await().atMost(LIMIT).until(() -> subscriber.errors.size() >= 3);
                assertThat(subscriber.subscribedThreads).isEmpty();

                RedisTestContainer.restore();
                restored[0] = true;
                subscriber.awaitSubscribed(1);
                assertThat(_publish(template, "after").block(LIMIT)).isEqualTo(1L);
                subscriber.awaitMessages("after");
                assertThat(subscriber.subscribedThreads).hasSize(1);
                subscriber.stop();
            });
        } finally {
            if (!restored[0]) {
                RedisTestContainer.restore();
            }
        }
    }
}
