package com.tradegene.api_gateway.commandservice.infrastructure.config;

import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/**
 * Redis 설정 값이 틀려 기동에 실패했을 때의 안내. Spring Boot의 기본 안내는 틀린 값을 그대로 로그에 적는데, 그 값에 Redis 주소가 들어 있을 수 있어 뺌.
 * (쿠버네티스는 redis라는 서비스가 있으면 REDIS_PORT에 tcp://주소:포트 모양의 값을 넣음)
 * 빈이 만들어지기 전에도 불리므로 META-INF/spring.factories에 등록함.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RedisFailureAnalyzer extends AbstractFailureAnalyzer<BindException> {

    private static final String REDIS_PREFIX = "spring.data.redis";

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, BindException cause) {
        String name = cause.getName().toString();
        if (!name.startsWith(REDIS_PREFIX)) {
            return null;
        }
        // 원인 예외의 문구에도 값이 있어 넘기지 않음 (DEBUG에서 로그에 남음)
        return new FailureAnalysis("Redis 설정 " + name + "의 값을 읽지 못함. 값에는 주소가 들어 있을 수 있어 적지 않음",
                "설정 파일의 이 값과 환경 변수 REDIS_HOST, REDIS_PORT를 확인함. REDIS_PORT는 숫자만 적음", null);
    }
}
