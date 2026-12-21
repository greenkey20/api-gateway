package com.tradegene.api_gateway.support;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import reactor.netty.http.client.HttpClient;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 테스트 전용 외부 연결 차단기 (SKEL-009 "테스트 중 밖으로 나가는 통신 0건"): 게이트웨이가 하위 서비스로 전달할 때 쓰는 HttpClient에
 * 붙어, 연결 대상 호스트가 loopback IP 문자열(127.0.0.1·::1)이 아니면 DNS 조회·연결 전에 오류로 끝냄.
 * localhost 같은 이름은 허용하지 않음: 이름은 hosts 설정에 따라 loopback 밖 IP로 풀릴 수 있어 문자열만으로는 보장할 수 없음 → 테스트 라우트는 127.0.0.1로 씀.
 * src/test/resources/META-INF/spring/…AutoConfiguration.imports로 등록 → 자동 설정을 쓰는 모든 테스트 컨텍스트에 붙음.
 * 판정은 호스트 문자열 비교만 함 (이름 풀이를 하지 않음 → 블로킹 없음).
 * - doOnConnect: 연결을 구독하는 순간(연결 시작 전)에 요청 주소의 호스트를 보고, 아니면 예외 → 연결 Mono가 취소되어 연결을 시작하지 않음
 * - doOnChannelInit(2차 차단): 그래도 채널이 만들어지면(이름 풀이·연결 직전) 대상이 loopback이 아닌 경우를 세고 채널을 닫음 → 수는 0이어야 함
 */
@AutoConfiguration
public class LoopbackOnlyHttpClientConfiguration {

    @Bean
    public LoopbackOnlyGuard loopbackOnlyGuard() {
        return new LoopbackOnlyGuard();
    }

    /** HttpClient에 감시를 붙이고 거절 수를 세는 빈 (컨텍스트마다 따로, static 상태 없음). */
    public static final class LoopbackOnlyGuard implements HttpClientCustomizer {

        private static final Set<String> LOOPBACK_HOSTS = Set.of("127.0.0.1", "::1", "[::1]");

        private final AtomicInteger rejectedCount = new AtomicInteger();

        private final AtomicInteger nonLoopbackChannelCount = new AtomicInteger();

        private final Queue<String> rejectedHosts = new ConcurrentLinkedQueue<>();

        @Override
        public HttpClient customize(HttpClient httpClient) {
            return httpClient
                    .doOnConnect(config -> _checkHost(_hostOf(config.uri())))
                    .doOnChannelInit((observer, channel, remoteAddress) -> {
                        if (!_isLoopback(_hostOf(remoteAddress))) {
                            nonLoopbackChannelCount.incrementAndGet();
                            channel.close();
                        }
                    });
        }

        /** 차단기가 거절한 연결 수. */
        public int rejectedCount() {
            return rejectedCount.get();
        }

        /** 1차 감시를 지나 채널까지 만들어진(그리고 2차로 닫은) loopback 밖 연결 수 (0이어야 함). */
        public int nonLoopbackChannelCount() {
            return nonLoopbackChannelCount.get();
        }

        public List<String> rejectedHosts() {
            return List.copyOf(rejectedHosts);
        }

        private void _checkHost(String host) {
            if (!_isLoopback(host)) {
                rejectedCount.incrementAndGet();
                rejectedHosts.add(String.valueOf(host));
                throw new IllegalStateException("테스트 중 loopback 밖 연결 차단: host=" + host);
            }
        }

        private static boolean _isLoopback(String host) {
            return host != null && LOOPBACK_HOSTS.contains(host.toLowerCase(Locale.ROOT));
        }

        /** 요청 주소 문자열의 호스트. 읽지 못하면 null (→ 거절). */
        private static String _hostOf(String uri) {
            if (uri == null) {
                return null;
            }
            try {
                return URI.create(uri).getHost();
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        /** 연결 대상 주소의 호스트 문자열 (getHostString은 이름 풀이를 하지 않음). */
        private static String _hostOf(SocketAddress address) {
            if (address instanceof InetSocketAddress inetSocketAddress) {
                return inetSocketAddress.getHostString();
            }
            return null;
        }
    }
}
