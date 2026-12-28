package com.tradegene.api_gateway.support;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

/**
 * 테스트 전용 Redis 외부 연결 차단기: 테스트 컨텍스트의 Redis 연결 빈이 127.0.0.1이 아닌 주소를 가리키면 컨텍스트가 뜨지 않음.
 * → 실제 Redis 주소가 테스트 설정에 섞여도 접속하기 전에 테스트가 실패함. 주소를 읽지 못해도 거절함.
 * src/test/resources/META-INF/spring/…AutoConfiguration.imports로 등록 → 자동 설정을 쓰는 모든 테스트 컨텍스트에 붙음
 * (HTTP 연결은 LoopbackOnlyHttpClientConfiguration, DB 연결은 LoopbackOnlyConnectionFactoryConfiguration이 막음).
 */
@AutoConfiguration
public class LoopbackOnlyRedisConfiguration {

    private static final String LOOPBACK_HOST = "127.0.0.1";

    @Bean
    public static BeanPostProcessor loopbackOnlyRedisGuard() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof RedisConnectionFactory || bean instanceof ReactiveRedisConnectionFactory) {
                    _checkHost(bean, beanName);
                }
                return bean;
            }
        };
    }

    /** 문구에 실제 주소를 넣지 않음 */
    private static void _checkHost(Object connectionFactory, String beanName) {
        if (!(connectionFactory instanceof LettuceConnectionFactory lettuce)) {
            throw new IllegalStateException("테스트 Redis 주소를 읽지 못해 차단: bean=" + beanName);
        }
        // 서버 1대를 가리키는 설정이 아니면(Sentinel, Cluster) getHostName이 localhost를 돌려주므로 함께 막힘
        if (!LOOPBACK_HOST.equals(lettuce.getHostName())) {
            throw new IllegalStateException("테스트 중 127.0.0.1 밖 Redis 주소 차단: bean=" + beanName);
        }
    }
}
