package com.tradegene.api_gateway.commandservice.application.service;

import static com.tradegene.api_gateway.support.FakeApiReader.serviceRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.commandservice.domain.service.RouteDomainService;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.support.FakeApiReader;
import com.tradegene.api_gateway.support.FakeRouteCacheStore;
import com.tradegene.api_gateway.support.FakeRouteReader;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/** 겹친 적재를 합치는 방법, 적재 하나의 전체 제한 시간, 로그와 지표, 신호를 보내는 조건. */
class RouteServiceTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static final List<Api> ONE = List.of(serviceRow(1, "bond-order"));

    private static final List<Api> TWO = List.of(serviceRow(1, "bond-order"), serviceRow(2, "rule"));

    private final FakeApiReader apiReader = new FakeApiReader(ONE);

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    // 신호와 조회가 일어난 순서
    private final List<String> calls = Collections.synchronizedList(new ArrayList<>());

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void collectLogs() {
        logs.start();
        ((Logger) LoggerFactory.getLogger("route-load")).addAppender(logs);
    }

    @AfterEach
    void stopLogs() {
        ((Logger) LoggerFactory.getLogger("route-load")).detachAppender(logs);
    }

    /* ===== 보조 ===== */

    private RouteService service(String routeSource, RouteCacheStore routeCacheStore, Duration reloadTimeout) {
        RouteLoadDomainServiceOutput.Row fileRoute = new RouteLoadDomainServiceOutput.Row();
        fileRoute.setRouteId("bond-order");
        fileRoute.setPredicates(List.of("Path=/app/bond-order/**"));
        fileRoute.setFilters(List.of("StripPrefix=2"));
        fileRoute.setUri(URI.create("http://bond-order:8000"));
        RouteDomainService routeDomainService = new RouteDomainService(apiReader, new FakeRouteReader(List.of(fileRoute)), routeCacheStore);
        ReflectionTestUtils.setField(routeDomainService, "routeSource", routeSource);
        ReflectionTestUtils.setField(routeDomainService, "loadTimeout", LIMIT);
        RouteService routeService = new RouteService(routeDomainService,
                input -> Mono.fromRunnable(() -> calls.add("신호")), meterRegistry);
        ReflectionTestUtils.setField(routeService, "routeSource", routeSource);
        ReflectionTestUtils.setField(routeService, "reloadTimeout", reloadTimeout);
        return routeService;
    }

    private int count(String result) {
        Counter counter = meterRegistry.find("api-gateway.route-reload").tag("result", result).counter();
        return counter == null ? 0 : (int) counter.count();
    }

    private List<String> logLines() {
        return logs.list.stream().map(event -> event.getLevel() + " " + event.getFormattedMessage()).toList();
    }

    /* ===== 합치기 ===== */

    @Test
    @DisplayName("적재 중에 여러 스레드가 101번 불러도 조회는 한 번만 더 일어나고, 모두 마지막 변경이 든 결과를 받음")
    void 기다리는_적재는_하나() {
        AtomicReference<List<Api>> table = new AtomicReference<>(ONE);
        AtomicInteger reads = new AtomicInteger();
        Sinks.Empty<Void> firstRead = Sinks.empty();
        apiReader.answers(() -> {
            List<Api> read = table.get();
            return reads.incrementAndGet() == 1 ? firstRead.asMono().thenMany(Flux.fromIterable(read)) : Flux.fromIterable(read);
        });
        FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();
        RouteService routeService = service(Code.ROUTE_SOURCE_DATABASE, routeCacheStore, LIMIT);

        CompletableFuture<Void> first = routeService.reload().toFuture();
        assertThat(reads).hasValue(1);
        List<CompletableFuture<Void>> others = IntStream.range(0, 100).parallel()
                .mapToObj(i -> routeService.reload().toFuture()).toList();
        // 이미 읽기 시작한 적재에 합치면 이 변경이 빠짐
        table.set(TWO);
        CompletableFuture<Void> last = routeService.reload().toFuture();
        assertThat(last).isNotDone();

        firstRead.tryEmitEmpty();
        first.join();
        others.forEach(CompletableFuture::join);
        last.join();

        assertThat(reads).hasValue(2);
        assertThat(routeCacheStore.replaced()).hasSize(2);
        assertThat(count("success")).isEqualTo(2);
    }

    @Test
    @DisplayName("여러 스레드가 저장하고 부르기를 되풀이해도, 부른 적재가 끝나면 부르기 전에 저장한 값까지 늘 반영돼 있음")
    void 시작과_합치기의_경쟁() {
        AtomicInteger saved = new AtomicInteger();
        AtomicInteger loaded = new AtomicInteger();
        AtomicInteger running = new AtomicInteger();
        AtomicInteger overlapped = new AtomicInteger();
        apiReader.answers(() -> {
            if (running.incrementAndGet() > 1) {
                overlapped.incrementAndGet();
            }
            int read = saved.get();
            return Flux.fromIterable(ONE).doOnComplete(() -> loaded.set(read));
        });
        RouteCacheStore routeCacheStore = new RouteCacheStore() {
            @Override
            public void replace(List<RouteLoadDomainServiceOutput.Row> routes) {
                running.decrementAndGet();
            }

            @Override
            public boolean isLoaded() {
                return true;
            }
        };
        RouteService routeService = service(Code.ROUTE_SOURCE_DATABASE, routeCacheStore, LIMIT);

        List<Boolean> reflected = IntStream.range(0, 2000).parallel().mapToObj(i -> {
            int mine = saved.incrementAndGet();
            routeService.reload().block(LIMIT);
            return loaded.get() >= mine;
        }).toList();

        assertThat(reflected).doesNotContain(false);
        assertThat(overlapped).as("겹쳐 실행된 적재").hasValue(0);
    }

    @Test
    @DisplayName("기다리던 쪽 하나가 취소해도 함께 기다리던 쪽은 결과를 받음")
    void 합친_뒤_취소() {
        Sinks.Empty<Void> firstRead = Sinks.empty();
        AtomicInteger reads = new AtomicInteger();
        apiReader.answers(() -> reads.incrementAndGet() == 1 ? firstRead.asMono().thenMany(Flux.fromIterable(ONE)) : Flux.fromIterable(TWO));
        FakeRouteCacheStore routeCacheStore = new FakeRouteCacheStore();
        RouteService routeService = service(Code.ROUTE_SOURCE_DATABASE, routeCacheStore, LIMIT);

        routeService.reload().subscribe();
        routeService.reload().subscribe().dispose();
        CompletableFuture<Void> joined = routeService.reload().toFuture();
        firstRead.tryEmitEmpty();

        joined.join();
        assertThat(reads).hasValue(2);
        assertThat(routeCacheStore.replaced()).hasSize(2);
    }

    /* ===== 전체 제한 시간 ===== */

    @Test
    @DisplayName("교체가 제한 시간을 넘기면 그 적재만 실패하고 다음 적재는 됨. 줄에서 기다린 시간은 제한 시간에 들어가지 않음")
    void 교체가_제한_시간을_넘김() {
        AtomicInteger replaces = new AtomicInteger();
        AtomicReference<Throwable> interrupted = new AtomicReference<>();
        CountDownLatch never = new CountDownLatch(1);
        RouteCacheStore routeCacheStore = new RouteCacheStore() {
            @Override
            public void replace(List<RouteLoadDomainServiceOutput.Row> routes) {
                try {
                    if (replaces.incrementAndGet() == 1) {
                        never.await();
                    } else {
                        Thread.sleep(300);
                    }
                } catch (InterruptedException e) {
                    interrupted.set(e);
                    throw new IllegalStateException(e);
                }
            }

            @Override
            public boolean isLoaded() {
                return true;
            }
        };
        RouteService routeService = service(Code.ROUTE_SOURCE_DATABASE, routeCacheStore, Duration.ofMillis(500));

        CompletableFuture<Void> stuck = routeService.reload().toFuture();
        await().atMost(LIMIT).until(() -> replaces.get() == 1);
        // 앞 적재를 기다린 시간과 자기 적재 300ms를 더하면 500ms를 넘음
        CompletableFuture<Void> next = routeService.reload().toFuture();

        assertThatThrownBy(stuck::join).hasCauseInstanceOf(DomainException.class).hasMessageContaining("적재 전체 제한 시간을 넘김");
        next.join();
        await().atMost(LIMIT).untilAsserted(() -> assertThat(interrupted.get()).as("교체하던 스레드의 중단 신호").isNotNull());
        assertThat(count("failure")).isEqualTo(1);
        assertThat(count("success")).isEqualTo(1);
    }

    /* ===== 로그와 지표 ===== */

    @ParameterizedTest(name = "{0}")
    @DisplayName("성공 로그는 처음과 실패 뒤 회복한 때만, 실패 로그는 매번 남김. 지표는 적재마다 셈")
    @ValueSource(strings = {Code.ROUTE_SOURCE_DATABASE, Code.ROUTE_SOURCE_COMPARE})
    void 로그와_지표(String routeSource) {
        RouteService routeService = service(routeSource, new FakeRouteCacheStore(), LIMIT);

        for (int i = 0; i < 3; i++) {
            routeService.reload().block(LIMIT);
        }
        assertThat(logLines()).singleElement().asString().startsWith("INFO ").contains("완료 count=1");

        apiReader.fails(new DataAccessResourceFailureException("test"));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> routeService.reload().block(LIMIT)).isInstanceOf(DataAccessResourceFailureException.class);
        }
        apiReader.returns(ONE);
        routeService.reload().block(LIMIT);
        routeService.reload().block(LIMIT);

        assertThat(logLines()).extracting(line -> line.substring(0, line.indexOf(' '))).containsExactly("INFO", "ERROR", "ERROR", "INFO");
        assertThat(count("success")).isEqualTo(5);
        assertThat(count("failure")).isEqualTo(2);
    }

    @Test
    @DisplayName("목록이 바뀌면 다시 로그를 남기고, 행의 순서만 바뀐 것은 같은 목록으로 봄")
    void 바뀐_목록_로그() {
        RouteService routeService = service(Code.ROUTE_SOURCE_DATABASE, new FakeRouteCacheStore(), LIMIT);

        routeService.reload().block(LIMIT);
        apiReader.returns(TWO);
        routeService.reload().block(LIMIT);
        apiReader.returns(List.of(TWO.get(1), TWO.get(0)));
        routeService.reload().block(LIMIT);

        assertThat(logLines()).containsExactly("INFO 라우트 적재 완료 count=1", "INFO 라우트 적재 완료 count=2");
    }

    /* ===== 신호 ===== */

    @Test
    @DisplayName("database면 신호를 보낸 뒤에 읽고, 자기 적재가 실패해도 신호는 나감")
    void 신호_뒤_적재() {
        apiReader.answers(() -> {
            calls.add("조회");
            return Flux.error(new DataAccessResourceFailureException("test"));
        });

        assertThatThrownBy(() -> service(Code.ROUTE_SOURCE_DATABASE, new FakeRouteCacheStore(), LIMIT).reloadAll().block(LIMIT))
                .isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(calls).containsExactly("신호", "조회");
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("compare는 신호 없이 적재만 하고, properties는 아무것도 하지 않으며 지표도 세지 않음")
    @CsvSource({Code.ROUTE_SOURCE_COMPARE + ", 1", Code.ROUTE_SOURCE_PROPERTIES + ", 0"})
    void 신호를_보내지_않는_원천(String routeSource, int loads) {
        service(routeSource, new FakeRouteCacheStore(), LIMIT).reloadAll().block(LIMIT);

        assertThat(calls).isEmpty();
        assertThat(count("success")).isEqualTo(loads);
        assertThat(count("failure")).isZero();
    }
}
