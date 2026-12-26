package com.tradegene.api_gateway.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** SourceRules를 실제 소스(src/main)에 적용하고, 규칙이 위반을 잡고 허용 모양을 통과시키는지도 확인함. */
class SourceRuleTest {

    private static final Path MAIN = Path.of("src/main/java/com/tradegene/api_gateway");

    private static final String APPLICATION_SERVICE = "commandservice/application/service/";

    private static final String DOMAIN_SERVICE = "commandservice/domain/service/";

    private static final String ADAPTER = "commandservice/infrastructure/adapter/";

    /** 파일 경로(MAIN 기준) → 소스. */
    private static Map<String, String> sources() throws IOException {
        Map<String, String> sources = new TreeMap<>();
        try (Stream<Path> files = Files.walk(MAIN)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                sources.put(MAIN.relativize(file).toString().replace('\\', '/'), Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return sources;
    }

    private static boolean isIn(String path, String... folders) {
        return Stream.of(folders).anyMatch(path::startsWith);
    }

    /** target에 맞는 소스가 1개 이상이고, 그중 violation인 파일이 없음. */
    private static void assertNone(BiPredicate<String, String> target, BiPredicate<String, String> violation) throws IOException {
        Map<String, String> targets = sources();
        targets.entrySet().removeIf(entry -> !target.test(entry.getKey(), entry.getValue()));
        assertThat(targets).as("검사 대상").isNotEmpty();

        targets.entrySet().removeIf(entry -> !violation.test(entry.getKey(), entry.getValue()));

        assertThat(targets.keySet()).isEmpty();
    }

    private static String className(String path) {
        return path.substring(path.lastIndexOf('/') + 1).replace(".java", "");
    }

    /* ===== 생성자 ===== */

    @Test
    @DisplayName("서비스, 어댑터, Code에는 직접 쓴 생성자가 없음 (@RequiredArgsConstructor를 씀)")
    void 생성자를_직접_쓰지_않음() throws IOException {
        assertNone((path, source) -> isIn(path, APPLICATION_SERVICE, DOMAIN_SERVICE, ADAPTER, "commandservice/domain/code/"),
                (path, source) -> SourceRules.declaresConstructor(source, className(path)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("직접 쓴 생성자를 모두 찾음")
    @ValueSource(strings = {
            "public class Code { public Code() { } }",
            "public class Code { private Code() { } }",
            "public class Code { Code () { } }",
            "public class Code { public Code(@Qualifier(\"a\") Parser a) { } }",
            "public class Code { public static final String URL = \"http://a\"; private Code() { } }"})
    void 생성자를_찾음(String source) {
        assertThat(SourceRules.declaresConstructor(source, "Code")).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("주석과 문자열 안의 생성자 모양, 객체 생성은 생성자로 보지 않음")
    @ValueSource(strings = {
            "public class Code { public static final String YES = \"Y\"; }",
            "public class Code { // private Code() { }\n }",
            "public class Code { /* private Code() {\n } */ }",
            "public class Code { Object a = new Code(); }",
            "public class Code { public static final String TEXT = \"private Code() { }\"; }"})
    void 생성자가_없으면_통과(String source) {
        assertThat(SourceRules.declaresConstructor(source, "Code")).isFalse();
    }
}
