package com.tradegene.api_gateway.support;

import org.springframework.http.HttpHeaders;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 소켓을 직접 다루는 테스트용 하위 서버 (127.0.0.1·임의 포트). MockDownstreamServer로는 만들 수 없는 상황을 만듦:
 * 요청을 다 받은 뒤 응답 없이 끊기(정상 종료·RST), 응답 헤더 뒤 본문을 조금씩 보내기, 상대가 연결을 끊었는지 확인하기.
 * 요청은 본문 끝까지(Content-Length·chunked) 읽은 뒤에만 1건으로 셈. 연결마다 전용 스레드를 씀 (이벤트 루프 아님 → 블로킹해도 됨).
 */
public final class RawDownstreamServer {

    /** 요청 1건을 다 받은 뒤 할 일. 소켓을 닫지 않고 끝내면 같은 연결에서 다음 요청을 기다림. */
    @FunctionalInterface
    public interface Script {

        void handle(Socket socket) throws IOException, InterruptedException;
    }

    /** 200·JSON 응답을 보내고 연결을 유지함. */
    public static final Script RESPOND_OK = socket -> respond(socket, "{\"status\":\"success\",\"content\":{}}");

    /** 응답 없이 정상 종료 (FIN). */
    public static final Script CLOSE = Socket::close;

    /** 응답 없이 강제 종료 (RST): SO_LINGER 0으로 닫으면 FIN 대신 RST가 나감. */
    public static final Script RESET = socket -> {
        socket.setSoLinger(true, 0);
        socket.close();
    };

    /** 응답하지 않고 연결만 유지함. */
    public static final Script SILENT = socket -> {
    };

    private final ServerSocket serverSocket;

    private final Queue<Socket> sockets = new ConcurrentLinkedQueue<>();

    private final Queue<ReceivedRequest> received = new ConcurrentLinkedQueue<>();

    private final AtomicInteger connectionCount = new AtomicInteger();

    private final AtomicInteger peerClosedCount = new AtomicInteger();

    private volatile Script script;

    private RawDownstreamServer(Script script) {
        this.script = script;
        try {
            this.serverSocket = new ServerSocket(0, 50, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        startThread(this::acceptLoop, "raw-downstream-accept");
    }

    public static RawDownstreamServer start(Script script) {
        return new RawDownstreamServer(script);
    }

    public void script(Script script) {
        this.script = script;
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + port();
    }

    /** 본문까지 다 받은 요청 수. */
    public int receivedCount() {
        return received.size();
    }

    public List<ReceivedRequest> receivedRequests() {
        return List.copyOf(received);
    }

    /** 받아들인 연결 수. */
    public int connectionCount() {
        return connectionCount.get();
    }

    /** 상대(게이트웨이)가 먼저 끊은 연결 수. */
    public int peerClosedCount() {
        return peerClosedCount.get();
    }

    public void clear() {
        received.clear();
        connectionCount.set(0);
        peerClosedCount.set(0);
    }

    public void stop() {
        closeQuietly(serverSocket);
        sockets.forEach(RawDownstreamServer::closeQuietly);
    }

    /** 200·JSON 응답을 한 번에 보냄. */
    public static void respond(Socket socket, String body) throws IOException {
        respond(socket, 200, "application/json", List.of(), body);
    }

    /** 상태·Content-Type·추가 헤더 줄("이름: 값")·본문을 정해 한 번에 보냄. */
    public static void respond(Socket socket, int status, String contentType, List<String> headerLines, String body)
            throws IOException {
        StringBuilder head = new StringBuilder("HTTP/1.1 " + status + " X\r\nContent-Type: " + contentType + "\r\n");
        headerLines.forEach(line -> head.append(line).append("\r\n"));
        head.append("Content-Length: ").append(body.getBytes(StandardCharsets.UTF_8).length).append("\r\n\r\n");
        write(socket, head + body);
    }

    public static void write(Socket socket, String text) throws IOException {
        OutputStream out = socket.getOutputStream();
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                sockets.add(socket);
                connectionCount.incrementAndGet();
                startThread(() -> serve(socket), "raw-downstream-conn");
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket socket) {
        try {
            InputStream in = new BufferedInputStream(socket.getInputStream());
            while (!socket.isClosed()) {
                ReceivedRequest request = readRequest(in);
                if (request == null) {
                    peerClosedCount.incrementAndGet();
                    return;
                }
                received.add(request);
                script.handle(socket);
            }
        } catch (IOException e) {
            // 서버가 스스로 닫은 경우는 빼고, 상대가 끊어 읽기·쓰기가 실패한 경우만 셈
            if (!socket.isClosed()) {
                peerClosedCount.incrementAndGet();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            closeQuietly(socket);
        }
    }

    /** 받은 요청 한 건. */
    public record ReceivedRequest(String requestLine, HttpHeaders headers, String body) {
    }

    /** 요청 1건을 끝까지 읽음. 요청이 다 오기 전에 연결이 끊기면 null. */
    private static ReceivedRequest readRequest(InputStream in) throws IOException {
        String requestLine = readLine(in);
        if (requestLine == null) {
            return null;
        }
        HttpHeaders headers = new HttpHeaders();
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            headers.add(line.substring(0, colon), line.substring(colon + 1).trim());
        }
        if (line == null) {
            return null;
        }
        boolean chunked = "chunked".equalsIgnoreCase(headers.getFirst(HttpHeaders.TRANSFER_ENCODING));
        String body = chunked ? readChunked(in) : readFixed(in, (int) Math.max(0, headers.getContentLength()));
        return body == null ? null : new ReceivedRequest(requestLine, headers, body);
    }

    private static String readFixed(InputStream in, int length) throws IOException {
        byte[] bytes = in.readNBytes(length);
        return bytes.length < length ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static String readChunked(InputStream in) throws IOException {
        StringBuilder body = new StringBuilder();
        while (true) {
            String sizeLine = readLine(in);
            if (sizeLine == null) {
                return null;
            }
            int size = Integer.parseInt(sizeLine.trim(), 16);
            String chunk = readFixed(in, size);
            if (chunk == null || readLine(in) == null) {
                return null;
            }
            if (size == 0) {
                return body.toString();
            }
            body.append(chunk);
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                return line.toString(StandardCharsets.ISO_8859_1).replace("\r", "");
            }
            line.write(b);
        }
        return null;
    }

    private static void startThread(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    private static void closeQuietly(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception e) {
            // 테스트 정리 중 오류는 무시함
        }
    }
}
