package com.tradegene.api_gateway.support;

import io.netty.handler.codec.http.HttpResponseStatus;
import org.springframework.http.HttpHeaders;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerRequest;
import reactor.netty.http.server.HttpServerResponse;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 하위 서비스 대신 쓰는 테스트용 HTTP 서버 (reactor-netty, 127.0.0.1·임의 포트) → 밖으로 나가는 통신 없음.
 * 경로별로 응답(상태·헤더·본문 바이트·지연)을 정해 두고, 받은 요청(메서드·경로·질의·헤더)을 기록함.
 * 상태는 인스턴스마다 따로 둠 (static 공유 상태 없음). 테스트 클래스가 인스턴스를 만들고 끝날 때 stop()을 부름.
 * 지연은 Mono.delay로 만듦 (이벤트 루프를 붙잡는 sleep을 쓰지 않음).
 */
public final class MockDownstreamServer {

    // 정해 두지 않은 경로에 돌려주는 상태. 테스트가 기대하지 않은 경로로 전달됐음을 드러내려고 흔하지 않은 값을 씀
    public static final int UNMATCHED_STATUS = 599;

    private final Map<String, Stub> stubs = new ConcurrentHashMap<>();

    private final Queue<ReceivedRequest> received = new ConcurrentLinkedQueue<>();

    private final DisposableServer server;

    private MockDownstreamServer() {
        this.server = HttpServer.create()
                // 이름 풀이 없이 IPv4 loopback에만 묶음 (localhost가 ::1로 풀리는 환경 차이를 피함)
                .host("127.0.0.1")
                .port(0)
                .handle(this::handle)
                .bindNow();
    }

    /** 127.0.0.1 임의 포트에 띄움. */
    public static MockDownstreamServer start() {
        return new MockDownstreamServer();
    }

    /** path(질의 제외, 정확히 같은 경로)에 돌려줄 응답을 정함. */
    public MockDownstreamServer stub(String path, Stub stub) {
        stubs.put(path, stub);
        return this;
    }

    public int port() {
        return server.port();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.port();
    }

    public int receivedCount() {
        return received.size();
    }

    public List<ReceivedRequest> receivedRequests() {
        return List.copyOf(received);
    }

    public void clearReceived() {
        received.clear();
    }

    /** 서버를 내림 (테스트 스레드에서 부름). */
    public void stop() {
        server.disposeNow();
    }

    private Mono<Void> handle(HttpServerRequest request, HttpServerResponse response) {
        String uri = request.uri();
        int queryStart = uri.indexOf('?');
        String path = queryStart < 0 ? uri : uri.substring(0, queryStart);
        String query = queryStart < 0 ? null : uri.substring(queryStart + 1);

        HttpHeaders headers = new HttpHeaders();
        request.requestHeaders().forEach(entry -> headers.add(entry.getKey(), entry.getValue()));
        received.add(new ReceivedRequest(request.method().name(), path, query, HttpHeaders.readOnlyHttpHeaders(headers)));

        Stub stub = stubs.getOrDefault(path, Stub.status(UNMATCHED_STATUS).body("no stub".getBytes()));

        // 요청 본문은 읽어 버린 뒤 응답함 (본문 내용은 기록하지 않음)
        return request.receive().then()
                .then(stub.delay.isZero() ? Mono.empty() : Mono.delay(stub.delay).then())
                .then(Mono.defer(() -> {
                    response.status(HttpResponseStatus.valueOf(stub.status));
                    stub.headers.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
                    return response.sendByteArray(Mono.just(stub.body)).then();
                }));
    }

    /** 받은 요청 한 건 (경로·질의는 받은 그대로, 디코딩하지 않음). */
    public record ReceivedRequest(String method, String path, String query, HttpHeaders headers) {
    }

    /** 경로 하나에 돌려줄 응답. */
    public static final class Stub {

        private final int status;

        private final Map<String, List<String>> headers = new LinkedHashMap<>();

        private byte[] body = new byte[0];

        private Duration delay = Duration.ZERO;

        private Stub(int status) {
            this.status = status;
        }

        public static Stub status(int status) {
            return new Stub(status);
        }

        public Stub header(String name, String value) {
            headers.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
            return this;
        }

        public Stub body(byte[] body) {
            this.body = body.clone();
            return this;
        }

        public Stub delay(Duration delay) {
            this.delay = delay;
            return this;
        }
    }
}
