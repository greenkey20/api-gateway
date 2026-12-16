package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.embedded.netty.NettyWebServer;
import org.springframework.boot.web.reactive.context.ReactiveWebServerApplicationContext;
import org.springframework.util.ClassUtils;

/**
 * 기동 테스트: Netty(WebFlux)로 뜨고 서블릿·Tomcat·tradegene-starter가 클래스패스에 없음을 확인함.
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
    @DisplayName("서블릿·Tomcat·Spring MVC·tradegene-starter 클래스가 클래스패스에 없음")
    @ValueSource(strings = {
            "jakarta.servlet.Servlet",
            "org.apache.catalina.startup.Tomcat",
            "org.springframework.web.servlet.DispatcherServlet",
            "com.tradegene.autoconfigure.ExceptionAutoConfiguration",
            "com.tradegene.utils.CommonUtil"
    })
    void 금지_클래스_부재(String className) {
        assertThat(ClassUtils.isPresent(className, getClass().getClassLoader())).isFalse();
    }
}
