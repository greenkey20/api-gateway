package com.tradegene.api_gateway.commandservice.infrastructure.config;

import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import com.tradegene.api_gateway.utils.CommonUtil;
import com.tradegene.api_gateway.web.RequestAttributes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.domain.ReactiveAuditorAware;
import org.springframework.data.r2dbc.config.EnableR2dbcAuditing;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/** 엔티티를 저장할 때 등록/수정 기록 칸(BaseEntity)에 넣을 로그인 아이디와 시각. */
@Configuration
@EnableR2dbcAuditing(auditorAwareRef = "auditorAware", dateTimeProviderRef = "dateTimeProvider")
public class AuditConfig {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /**
     * 로그인 아이디. 처리 도중 스레드가 바뀌므로 스레드에 묶인 값이 아니라 Reactor Context에서 읽음.
     * 없으면 다른 값으로 대신하지 않고 저장을 거절함 (빈 Mono를 돌려주면 그 칸이 빠진 채 저장됨).
     */
    @Bean
    public ReactiveAuditorAware<String> auditorAware() {
        return () -> Mono.deferContextual(context -> {
            String employeeNumber = context.getOrDefault(RequestAttributes.EMPLOYEE_NUMBER, null);
            if (CommonUtil.isNullOrBlank(employeeNumber)) {
                return Mono.error(new DomainException(ErrorInfo.ERROR_0001, "아이디"));
            }
            return Mono.just(employeeNumber);
        });
    }

    /**
     * JVM 시간대와 관계없이 한국 시각. 기존 서비스가 DB에 넣는 시각과 같음.
     * DB 칸이 마이크로초까지라 맞춰 자름 → 저장한 객체와 다시 조회한 값이 같음.
     */
    @Bean
    public DateTimeProvider dateTimeProvider() {
        return () -> Optional.of(LocalDateTime.now(KST).truncatedTo(ChronoUnit.MICROS));
    }
}
