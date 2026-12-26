package com.tradegene.api_gateway.commandservice.infrastructure.config;

import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;

/**
 * 하위 서비스를 부르는 HTTP 클라이언트 설정. 라우트용(Spring Cloud Gateway가 만듦)과 common용(commonWebClient)은 서로 다른 클라이언트이고,
 * HttpClientCustomizer 빈은 두 클라이언트 모두에 붙음.
 */
@Configuration
public class HttpClientConfig {

    @Value("${gateway.common.url}")
    private String commonUrl;

    @Value("${gateway.common.connect-timeout}")
    private Duration commonConnectTimeout;

    /** reactor-netty의 자동 재전송을 끔: 기본값은 연결이 끊기면 POST도 한 번 다시 보낼 수 있음 (ADR-032). */
    @Bean
    public HttpClientCustomizer disableRetryHttpClientCustomizer() {
        return httpClient -> httpClient.disableRetry(true);
    }

    @Bean
    public WebClient commonWebClient(WebClient.Builder builder, ObjectProvider<HttpClientCustomizer> customizers) {
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, Math.toIntExact(commonConnectTimeout.toMillis()));
        for (HttpClientCustomizer customizer : customizers.orderedStream().toList()) {
            httpClient = customizer.customize(httpClient);
        }

        return builder.baseUrl(commonUrl)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .build();
    }
}
