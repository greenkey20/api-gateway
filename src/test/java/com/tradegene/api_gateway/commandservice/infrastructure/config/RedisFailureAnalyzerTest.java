package com.tradegene.api_gateway.commandservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** 설정 값이 틀려 기동에 실패할 때의 안내: Redis 설정이면 값을 빼고, 다른 설정이면 Spring Boot의 안내 그대로임. 192.0.2.1은 문서용 예약 주소. */
@ExtendWith(OutputCaptureExtension.class)
class RedisFailureAnalyzerTest {

    @ImportAutoConfiguration(RedisAutoConfiguration.class)
    static class RedisApp {
    }

    @ConfigurationProperties("other")
    static class OtherProperties {

        private int port;

        public void setPort(int port) {
            this.port = port;
        }
    }

    @EnableConfigurationProperties(OtherProperties.class)
    static class OtherApp {
    }

    private static Throwable start(Class<?> app, String... arguments) {
        return catchThrowable(() -> new SpringApplicationBuilder(app).web(WebApplicationType.NONE).run(arguments));
    }

    @Test
    @DisplayName("Redis 포트가 숫자가 아니면 설정 이름과 할 일만 나오고 값은 나오지 않음")
    void Redis_설정(CapturedOutput output) {
        assertThat(start(RedisApp.class, "--spring.data.redis.port=tcp://192.0.2.1:6379")).isNotNull();

        assertThat(output.getAll()).contains("APPLICATION FAILED TO START", "spring.data.redis.port", "REDIS_PORT")
                .doesNotContain("192.0.2.1");
    }

    @Test
    @DisplayName("다른 설정의 안내는 바뀌지 않음")
    void 다른_설정(CapturedOutput output) {
        assertThat(start(OtherApp.class, "--other.port=not-a-number")).isNotNull();

        assertThat(output.getAll()).contains("APPLICATION FAILED TO START", "Property: other.port", "not-a-number");
    }
}
