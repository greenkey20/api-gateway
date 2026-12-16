package com.tradegene.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * 로그 한 줄 형식 테스트: logback-spring.xml이 적용된 Spring 컨텍스트에서
 * "시각(KST, 마이크로초) [레벨] [traceId] [스레드] 메시지" 형식으로 찍히는지 확인함.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class LogFormatTest {

    private static final Logger log = LoggerFactory.getLogger(LogFormatTest.class);

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS");

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private static String findLine(CapturedOutput output, String message) {
        List<String> lines = output.getOut().lines().filter(line -> line.endsWith(message)).toList();
        assertThat(lines).as("메시지가 찍힌 줄").hasSize(1);
        return lines.get(0);
    }

    @Test
    @DisplayName("MDC traceId가 있으면 [traceId] 칸에 찍히고 시각은 한국 시각 마이크로초")
    void 추적_ID_있는_줄(CapturedOutput output) {
        String message = "log-format-test-message-1";
        MDC.put("traceId", "test-trace-1");

        log.info(message);

        String line = findLine(output, message);
        Matcher matcher = Pattern.compile(
                "^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{6}) \\[INFO\\] \\[test-trace-1\\] \\[[^\\]]+\\] "
                        + Pattern.quote(message) + "$")
                .matcher(line);
        assertThat(matcher.matches()).as("로그 줄: %s", line).isTrue();

        LocalDateTime logged = LocalDateTime.parse(matcher.group(1), TIME_FORMAT);
        LocalDateTime nowKst = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        assertThat(Duration.between(logged, nowKst).abs()).isLessThanOrEqualTo(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("MDC traceId가 없으면 [] 칸으로 찍힘")
    void 추적_ID_없는_줄(CapturedOutput output) {
        String message = "log-format-test-message-2";

        log.info(message);

        String line = findLine(output, message);
        assertThat(line).matches(
                "^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{6} \\[INFO\\] \\[\\] \\[[^\\]]+\\] "
                        + Pattern.quote(message) + "$");
    }
}
