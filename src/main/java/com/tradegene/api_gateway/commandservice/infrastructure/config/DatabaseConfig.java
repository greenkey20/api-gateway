package com.tradegene.api_gateway.commandservice.infrastructure.config;

import com.tradegene.api_gateway.utils.CommonUtil;
import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.ConnectionPoolConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PostgreSQL 연결 풀 (R2DBC, ADR-002). 이 빈이 있어 Spring Boot는 연결 풀을 따로 만들지 않음.
 * - 접속 주소는 기존 서비스와 같은 DB_URL(JDBC 형식)을 받아 호스트·포트·DB 이름만 꺼내 씀.
 *   jdbc:postgresql://<호스트>:<포트>/<DB> 모양이 아니면(파라미터·% 문자·여러 호스트·사용자 정보 포함) 기동 실패
 * - 주소·사용자·비밀번호가 없거나 비어도 기동 실패. 비밀번호는 예외 문구에 나오지 않게 Environment로 읽음 (ADR-018)
 * - 연결은 처음 쓸 때 맺음 → DB가 멈춰 있어도 기동함
 */
@Configuration
public class DatabaseConfig {

    private static final String URL_PROPERTY = "gateway.database.url";

    private static final String USERNAME_PROPERTY = "gateway.database.username";

    private static final String PASSWORD_PROPERTY = "gateway.database.password";

    // 허용하는 글자만 적음 → '?', '%', '@', ',', 공백이 들어 있으면 맞지 않음
    private static final Pattern JDBC_URL =
            Pattern.compile("jdbc:postgresql://([A-Za-z0-9._-]+):([0-9]{1,5})/([A-Za-z0-9._-]+)");

    private static final int MAX_PORT = 65535;

    // 풀에서 연결을 얻을 때 시도하는 횟수 (처음 1번 + 다시 1번)
    private static final int ACQUIRE_ATTEMPTS = 2;

    // DB의 pg_stat_activity에 보이는 이름
    private static final String APPLICATION_NAME = "api-gateway";

    @Value("${gateway.database.url}")
    private String url;

    @Value("${gateway.database.username}")
    private String username;

    @Value("${gateway.database.pool.max-size}")
    private int maxSize;

    @Value("${gateway.database.pool.max-acquire-time}")
    private Duration maxAcquireTime;

    @Value("${gateway.database.connect-timeout}")
    private Duration connectTimeout;

    @Value("${gateway.database.statement-timeout}")
    private Duration statementTimeout;

    /** dispose: 종료할 때 연결을 닫고 끝날 때까지 기다림. */
    @Bean(destroyMethod = "dispose")
    public ConnectionPool connectionPool(Environment environment) {
        _checkLimits();
        _checkRequired(URL_PROPERTY, url);
        _checkRequired(USERNAME_PROPERTY, username);

        Matcher address = JDBC_URL.matcher(url);
        if (!address.matches()) {
            throw _invalidUrl();
        }
        int port = Integer.parseInt(address.group(2));
        if (port < 1 || port > MAX_PORT) {
            throw _invalidUrl();
        }

        PostgresqlConnectionConfiguration connectionConfiguration = PostgresqlConnectionConfiguration.builder()
                .host(address.group(1))
                .port(port)
                .database(address.group(3))
                .username(username)
                .password(_password(environment))
                .applicationName(APPLICATION_NAME)
                .connectTimeout(connectTimeout)
                .statementTimeout(statementTimeout)
                .tcpKeepAlive(true)
                .build();

        return new ConnectionPool(ConnectionPoolConfiguration.builder(new PostgresqlConnectionFactory(connectionConfiguration))
                .initialSize(0)
                .maxSize(maxSize)
                // DB가 끊은 연결을 받으면 한 번 더 시도함 (끊긴 연결이 여러 개면 처음 한두 번의 호출은 실패할 수 있음). 제한 시간은 시도마다 따로 재므로 설정 값을 나눠, 합쳐서 설정 값을 넘지 않게 함
                .acquireRetry(ACQUIRE_ATTEMPTS - 1)
                .maxAcquireTime(maxAcquireTime.dividedBy(ACQUIRE_ATTEMPTS))
                // connectTimeout은 TCP 연결까지만 봄. 연결은 받고 응답하지 않는 DB면 그 접속이 풀의 자리를 차지한 채 남음 → 연결이 maxSize를 넘지 않음.
                // 여기서 만드는 시간을 제한하면 자리만 비고 드라이버가 소켓은 닫지 않아, 다시 부를 때마다 연결이 쌓임.
                // 자리는 DB가 답하거나 끊을 때, 또는 상대 호스트가 사라져 keepalive가 실패할 때(간격은 운영체제 설정, 리눅스 기본값이면 약 2시간 11분) 풀림. 호스트가 살아 있는 채 답만 없으면 keepalive로는 풀리지 않음 (ADR-040 4-4절)
                .build());
    }

    /** ${DB_PASSWORD}를 풀지 못한 예외의 문구에는 비밀번호가 들어갈 수 있어 원인으로 붙이지 않음 */
    private String _password(Environment environment) {
        String password;
        try {
            password = environment.getProperty(PASSWORD_PROPERTY);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(PASSWORD_PROPERTY + " 설정의 환경 변수를 읽지 못함");
        }
        _checkRequired(PASSWORD_PROPERTY, password);
        return password;
    }

    /** 대체값 없이 거절 (CLAUDE.md 2절) */
    private void _checkRequired(String property, String value) {
        if (CommonUtil.isNullOrBlank(value)) {
            throw new IllegalStateException(property + " 설정이 없거나 비어 있음");
        }
    }

    private IllegalStateException _invalidUrl() {
        return new IllegalStateException(URL_PROPERTY
                + " 설정이 jdbc:postgresql://<호스트>:<포트>/<DB> 형식이 아님 (? 뒤 파라미터와 % 문자는 받지 않음)");
    }

    /** 0은 라이브러리나 DB에서 "제한 없음"이 될 수 있어 받지 않음 */
    private void _checkLimits() {
        if (maxSize < 1) {
            throw new IllegalStateException("gateway.database.pool.max-size 설정은 1 이상이어야 함");
        }
        _checkTimeout("gateway.database.pool.max-acquire-time", maxAcquireTime);
        _checkTimeout("gateway.database.connect-timeout", connectTimeout);
        _checkTimeout("gateway.database.statement-timeout", statementTimeout);
    }

    private void _checkTimeout(String property, Duration timeout) {
        if (timeout.toMillis() < 1) {
            throw new IllegalStateException(property + " 설정은 1ms 이상이어야 함");
        }
    }
}
