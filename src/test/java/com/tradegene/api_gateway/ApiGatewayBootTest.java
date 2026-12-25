package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.embedded.netty.NettyWebServer;
import org.springframework.boot.web.reactive.context.ReactiveWebServerApplicationContext;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.util.ClassUtils;

import com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway.JwtAuthenticationFilter;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway.ReservedPathFilter;
import com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway.RouteDeadlineFilter;

import io.r2dbc.spi.ConnectionFactory;

/**
 * 기동 테스트: Netty(WebFlux)로 뜨고 서블릿·Tomcat·tradegene-starter가 클래스패스에 없음을 확인함.
 * 전역 필터의 실행 순서도 확인함.
 * spring-jdbc는 spring-data-r2dbc가 가져오므로, JDBC 드라이버·HikariCP와 DataSource 빈이 없는 것으로 블로킹 DB 접속이 없음을 확인함.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiGatewayBootTest {

    @Autowired
    private ReactiveWebServerApplicationContext context;

    @Test
    @DisplayName("웹 서버는 Netty임")
    void 웹_서버는_Netty() {
        assertThat(context.getWebServer()).isInstanceOf(NettyWebServer.class);
    }

    @ParameterizedTest(name = "{0} 클래스가 없음")
    @DisplayName("서블릿·Tomcat·Spring MVC·tradegene-starter·JDBC 드라이버·HikariCP 클래스가 클래스패스에 없음")
    @ValueSource(strings = {
            "jakarta.servlet.Servlet",
            "org.apache.catalina.startup.Tomcat",
            "org.springframework.web.servlet.DispatcherServlet",
            "com.tradegene.autoconfigure.ExceptionAutoConfiguration",
            "com.tradegene.utils.CommonUtil",
            "org.postgresql.Driver",
            "com.zaxxer.hikari.HikariDataSource"
    })
    void 금지_클래스_부재(String className) {
        assertThat(ClassUtils.isPresent(className, getClass().getClassLoader())).isFalse();
    }

    @Test
    @DisplayName("JDBC DataSource 빈이 없음 (DB는 R2DBC로만 접속함)")
    void DataSource_빈_부재() {
        assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
        assertThat(context.getBeanNamesForType(ConnectionFactory.class)).containsExactly("connectionPool");
    }

    @Test
    @DisplayName("게이트웨이가 만든 전역 필터는 예약 경로, 라우트 제한 시간, 인증 순서로 실행됨")
    void 전역_필터_순서() {
        List<Class<?>> filters = context.getBeanProvider(GlobalFilter.class).orderedStream()
                .<Class<?>>map(AopUtils::getTargetClass)
                .filter(type -> type.getPackageName().startsWith("com.tradegene.api_gateway"))
                .toList();

        assertThat(filters).containsExactly(ReservedPathFilter.class, RouteDeadlineFilter.class, JwtAuthenticationFilter.class);
    }
}
