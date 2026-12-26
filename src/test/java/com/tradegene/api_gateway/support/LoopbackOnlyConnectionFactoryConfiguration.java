package com.tradegene.api_gateway.support;

import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.Wrapped;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 테스트 전용 DB 외부 연결 차단기: 테스트 컨텍스트의 R2DBC 연결 빈(ConnectionFactory)이 127.0.0.1이 아닌 주소를 가리키면 컨텍스트가 뜨지 않음.
 * → 실제 DB 주소가 테스트 설정에 섞여도 접속하기 전에 테스트가 실패함. 주소를 읽지 못해도 거절함.
 * src/test/resources/META-INF/spring/…AutoConfiguration.imports로 등록 → 자동 설정을 쓰는 모든 테스트 컨텍스트에 붙음
 * (HTTP 연결은 LoopbackOnlyHttpClientConfiguration이 막음).
 */
@AutoConfiguration
public class LoopbackOnlyConnectionFactoryConfiguration {

    private static final String LOOPBACK_HOST = "127.0.0.1";

    // 드라이버가 접속 설정을 읽는 방법을 공개하지 않아 toString에서 호스트를 꺼냄 (비밀번호는 드라이버가 가림)
    private static final Pattern HOST = Pattern.compile("\\bhost='([^']*)'");

    @Bean
    public static BeanPostProcessor loopbackOnlyConnectionFactoryGuard() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof ConnectionFactory connectionFactory) {
                    _checkHost(connectionFactory, beanName);
                }
                return bean;
            }
        };
    }

    /** 문구에 실제 주소를 넣지 않음 */
    private static void _checkHost(ConnectionFactory connectionFactory, String beanName) {
        Object driver = connectionFactory;
        while (driver instanceof Wrapped<?> wrapped) {
            driver = wrapped.unwrap();
        }
        Matcher host = HOST.matcher(String.valueOf(driver));
        boolean found = false;
        while (host.find()) {
            found = true;
            if (!LOOPBACK_HOST.equals(host.group(1))) {
                throw new IllegalStateException("테스트 중 127.0.0.1 밖 DB 주소 차단: bean=" + beanName);
            }
        }
        if (!found) {
            throw new IllegalStateException("테스트 DB 주소를 읽지 못해 차단: bean=" + beanName);
        }
    }
}
