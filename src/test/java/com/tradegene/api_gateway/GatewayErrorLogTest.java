package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;

import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;

import reactor.core.publisher.Mono;

/**
 * 전역 예외 처리기 로그 테스트 (ADR-022): 4xx 업무 거절 = WARN 1줄(스택 없음), 5xx = ERROR + 스택,
 * 프레임워크 4xx = WARN 1줄, 경로 없음(404) = 처리기 로그 없음(접근 로그만), 토큰·쿠키 값은 로그에 남지 않음.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@ExtendWith(OutputCaptureExtension.class)
class GatewayErrorLogTest {

    private static final String TOKEN_TEXT = "test-only-token-value";

    private static final String COOKIE_TEXT = "test-only-cookie-value";

    @Autowired
    private WebTestClient webTestClient;

    @TestConfiguration
    static class LogRoutes {

        @Bean
        RouterFunction<ServerResponse> logTestRoutes() {
            return route(RequestPredicates.GET("/test-log/forbidden"),
                    request -> Mono.error(new DomainException(ErrorInfo.ERROR_1002)))
                    .andRoute(RequestPredicates.GET("/test-log/domain-server"),
                            request -> Mono.error(new DomainException(ErrorInfo.ERROR_9999)))
                    .andRoute(RequestPredicates.GET("/test-log/runtime"),
                            request -> Mono.error(new RuntimeException("test-log-runtime")));
        }
    }

    private static List<String> linesWith(CapturedOutput output, String text) {
        return output.getOut().lines().filter(line -> line.contains(text)).toList();
    }

    /** 메시지 줄 바로 다음 줄이 스택(\tat …)인지 */
    private static boolean hasStackAfter(CapturedOutput output, String text) {
        List<String> lines = output.getOut().lines().toList();
        for (int i = 0; i < lines.size() - 1; i++) {
            if (lines.get(i).contains(text)) {
                return lines.stream().skip(i + 1).limit(5).anyMatch(next -> next.startsWith("\tat "));
            }
        }
        return false;
    }

    @Test
    @DisplayName("4xx DomainException(1002)은 WARN 한 줄(메서드·경로·코드)이고 스택이 없음")
    void 업무_거절_WARN(CapturedOutput output) {
        webTestClient.get().uri("/test-log/forbidden").exchange().expectStatus().isForbidden();

        List<String> lines = linesWith(output, "path=/test-log/forbidden");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[WARN]", "요청 거절", "method=GET", "errorCode=1002");
        assertThat(hasStackAfter(output, "path=/test-log/forbidden")).isFalse();
    }

    @Test
    @DisplayName("5xx DomainException(9999)은 ERROR와 스택")
    void 도메인_5xx_ERROR(CapturedOutput output) {
        webTestClient.get().uri("/test-log/domain-server").exchange().expectStatus().is5xxServerError();

        List<String> lines = linesWith(output, "path=/test-log/domain-server");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[ERROR]", "게이트웨이 오류", "errorCode=9999");
        assertThat(hasStackAfter(output, "path=/test-log/domain-server")).isTrue();
    }

    @Test
    @DisplayName("처리하지 않은 예외는 ERROR와 스택")
    void 처리하지_않은_예외_ERROR(CapturedOutput output) {
        webTestClient.get().uri("/test-log/runtime").exchange().expectStatus().is5xxServerError();

        List<String> lines = linesWith(output, "path=/test-log/runtime");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[ERROR]", "게이트웨이 내부 오류");
        assertThat(hasStackAfter(output, "path=/test-log/runtime")).isTrue();
    }

    @Test
    @DisplayName("프레임워크 4xx(405)는 WARN 한 줄이고 스택이 없음")
    void 프레임워크_4xx_WARN(CapturedOutput output) {
        webTestClient.post().uri("/metrics/health").exchange().expectStatus().isEqualTo(405);

        List<String> lines = linesWith(output, "path=/metrics/health");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("[WARN]", "요청 거절", "status=405");
        assertThat(hasStackAfter(output, "path=/metrics/health")).isFalse();
    }

    @Test
    @DisplayName("경로 없음(404)은 처리기 로그를 남기지 않음 (접근 로그 줄은 제외하고 봄)")
    void 경로_없음_처리기_로그_없음(CapturedOutput output) {
        webTestClient.get().uri("/test-log/no-such-path").exchange().expectStatus().isNotFound();

        assertThat(linesWith(output, "/test-log/no-such-path"))
                .filteredOn(line -> !line.contains("] access method=")).isEmpty();
    }

    @Test
    @DisplayName("거절·내부 오류 로그에 Authorization·쿠키 값이 남지 않음")
    void 토큰_미기록(CapturedOutput output) {
        webTestClient.get().uri("/test-log/forbidden")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_TEXT)
                .cookie("test_token", COOKIE_TEXT)
                .exchange().expectStatus().isForbidden();
        webTestClient.get().uri("/test-log/runtime")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_TEXT)
                .cookie("test_token", COOKIE_TEXT)
                .exchange().expectStatus().is5xxServerError();

        assertThat(output.getOut()).doesNotContain(TOKEN_TEXT).doesNotContain(COOKIE_TEXT);
    }
}
