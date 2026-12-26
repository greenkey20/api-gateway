package com.tradegene.api_gateway.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** SourceRules를 실제 소스(src/main)에 적용하고, 규칙이 위반을 잡고 허용 모양을 통과시키는지도 확인함. */
class SourceRuleTest {

    private static final Path MAIN = Path.of("src/main/java/com/tradegene/api_gateway");

    private static final String APPLICATION_SERVICE = "commandservice/application/service/";

    private static final String DOMAIN_SERVICE = "commandservice/domain/service/";

    private static final String ADAPTER = "commandservice/infrastructure/adapter/";

    /** 파일 경로(root 기준) → 소스. */
    private static Map<String, String> sources(Path root) throws IOException {
        Map<String, String> sources = new TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                sources.put(root.relativize(file).toString().replace('\\', '/'), Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return sources;
    }

    private static boolean isIn(String path, String... folders) {
        return Stream.of(folders).anyMatch(path::startsWith);
    }

    /** target에 맞는 소스가 1개 이상이고, 그중 violation인 파일이 없음. */
    private static void assertNone(BiPredicate<String, String> target, BiPredicate<String, String> violation) throws IOException {
        Map<String, String> targets = sources(MAIN);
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
    @DisplayName("서비스, 어댑터, Code, RequestAttributes에는 직접 쓴 생성자가 없음 (@RequiredArgsConstructor를 씀)")
    void 생성자를_직접_쓰지_않음() throws IOException {
        assertNone((path, source) -> isIn(path, APPLICATION_SERVICE, DOMAIN_SERVICE, ADAPTER, "commandservice/domain/code/", "web/RequestAttributes"),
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

    /* ===== 메서드와 필드의 설명 ===== */

    @Test
    @DisplayName("메서드 위의 설명은 Javadoc으로 적음 (private 메서드도 같음)")
    void hasMethodLineComment_소스() throws IOException {
        assertNone((path, source) -> true, (path, source) -> SourceRules.hasMethodLineComment(source));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "class A {\n    // 설명\n    void a() { }\n}",
            "class A {\n    // 설명 1\n    // 설명 2\n    private static <T> Map<String, List<T>> _a(T b) { }\n}",
            "class A {\n    // 설명\n    @Bean(name = \"a\")\n    public Object a() { return null; }\n}",
            "class A {\n    @Bean\n    // 설명\n    public Object a() { return null; }\n}",
            "class A {\n    // 설명\n    private byte[] _a() { return null; }\n}",
            "class A {\n    // 설명\n    public A(String b) { }\n}",
            "enum A {\n    B(\"1\");\n    // 설명\n    A(String b) { }\n}",
            "class A {\n    // 설명\n    public @Nullable String a() { return null; }\n}",
            "interface A {\n    // 설명\n    Mono<Void> a();\n}"})
    void hasMethodLineComment_찾음(String source) {
        assertThat(SourceRules.hasMethodLineComment(source)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "class A {\n    /** 설명. */\n    void a() { }\n}",
            "class A {\n    // 설명\n    private final Object a = b();\n}",
            "class A {\n    int a; // 설명\n    void b() { }\n}",
            "class A {\n    // 구역 설명\n\n    void a() { }\n}",
            "enum A {\n    // 설명\n    B(\"1\");\n}",
            "enum A {\n    // 설명\n    @Deprecated\n    B(\"1\");\n}",
            "enum A {\n    // 설명\n    B(\"1\", C) { };\n}",
            "void a() {\n    // 설명\n    b(c);\n}",
            "void a() {\n    // 설명\n    return b(c);\n}",
            "void a() {\n    // 설명\n    throw new B(c);\n}",
            "void a() {\n    // 설명\n    if (b) { }\n}",
            "void a() {\n    // 설명\n    String b = c(d);\n}"})
    void hasMethodLineComment_통과(String source) {
        assertThat(SourceRules.hasMethodLineComment(source)).isFalse();
    }

    @Test
    @DisplayName("필드의 설명은 // 주석으로 적음. Javadoc은 클래스와 메서드의 설명에만 씀")
    void hasFieldJavadoc_소스() throws IOException {
        assertNone((path, source) -> true, (path, source) -> SourceRules.hasFieldJavadoc(source));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "class A {\n    /** 설명. */\n    int a;\n}",
            "class A {\n    /** 설명. */\n    // class 이야기\n    int a;\n}",
            "class A {\n    /** 설명. */\n    @Value(\"${a}\")\n    private String a;\n}",
            "class A {\n    /** 설명. */\n    private final Map<String, Object> a = b();\n}",
            "enum A {\n    /** 설명. */\n    B(\"1\");\n}",
            "enum A {\n    /** 설명. */\n    @Deprecated\n    B(\"1\");\n}"})
    void hasFieldJavadoc_찾음(String source) {
        assertThat(SourceRules.hasFieldJavadoc(source)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "/** 설명. */\npublic class A { }",
            "/** 설명. */\n@Order(-2)\n@Bean(name = \"a\")\npublic final class A { }",
            "class A {\n    /** 설명. */\n    private static final class B { }\n}",
            "class A {\n    /** 설명. */\n    @Bean(name = \"a\")\n    public Object a() { return null; }\n}",
            "interface A {\n    /** 설명. */\n    Mono<Void> a();\n}",
            "enum A {\n    B(\"1\");\n    /** 설명. */\n    A(String b, HttpStatus c) { }\n}",
            "class A {\n    // 설명\n    int a;\n    String path = \"/app/**\";\n    /* 구역 */\n}"})
    void hasFieldJavadoc_통과(String source) {
        assertThat(SourceRules.hasFieldJavadoc(source)).isFalse();
    }

    /* ===== instanceof ===== */

    @Test
    @DisplayName("instanceof 안에서 변수를 선언하지 않음 (확인한 뒤 형 변환)")
    void hasInstanceofVariable_소스() throws IOException {
        assertNone((path, source) -> true, (path, source) -> SourceRules.hasInstanceofVariable(source));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "if (a instanceof String b) { }",
            "if (!(a instanceof String b) || b.isBlank()) { }",
            "if (a instanceof Map.Entry<?, ?> e) { }",
            "if (a instanceof final String b) { }"})
    void hasInstanceofVariable_찾음(String source) {
        assertThat(SourceRules.hasInstanceofVariable(source)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "if (a instanceof String) { }",
            "if (a instanceof String && b) { }",
            "return a instanceof String ? 1 : 2;",
            "// a instanceof String b",
            "if (a instanceof String\n        || b) { }"})
    void hasInstanceofVariable_통과(String source) {
        assertThat(SourceRules.hasInstanceofVariable(source)).isFalse();
    }

    /* ===== switch ===== */

    @Test
    @DisplayName("화살표 switch를 쓰지 않음")
    void hasArrowSwitch_소스() throws IOException {
        assertNone((path, source) -> true, (path, source) -> SourceRules.hasArrowSwitch(source));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "switch (a) { case 1 -> b(); }",
            "switch (a) { case A, B -> { } }",
            "switch (a) { default -> b(); }"})
    void hasArrowSwitch_찾음(String source) {
        assertThat(SourceRules.hasArrowSwitch(source)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "switch (a) { case 1: run(() -> b()); break; default: c(x -> x); }",
            "list.forEach(a -> b());",
            "String text = \"case 1 -> \";"})
    void hasArrowSwitch_통과(String source) {
        assertThat(SourceRules.hasArrowSwitch(source)).isFalse();
    }

    /* ===== import ===== */

    @Test
    @DisplayName("한 패키지에서 5개 이상을 가져오면 와일드카드로 적음")
    void hasManySingleImports_소스() throws IOException {
        assertNone((path, source) -> true, (path, source) -> SourceRules.hasManySingleImports(source));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "import a.b.A;\nimport a.b.B;\nimport a.b.C;\nimport a.b.D;\nimport a.b.E;\n"})
    void hasManySingleImports_찾음(String source) {
        assertThat(SourceRules.hasManySingleImports(source)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "import a.b.A;\nimport a.b.B;\nimport a.b.C;\nimport a.b.D;\nimport a.b.c.E;\n",
            "import a.b.*;\nimport static a.b.C.A;\nimport static a.b.C.B;\nimport static a.b.C.D;\nimport static a.b.C.E;\nimport static a.b.C.F;\n"})
    void hasManySingleImports_통과(String source) {
        assertThat(SourceRules.hasManySingleImports(source)).isFalse();
    }

    /* ===== 구역 주석 ===== */

    @Test
    @DisplayName("서비스에는 구역 주석이 있음")
    void 구역_주석() throws IOException {
        assertNone((path, source) -> isIn(path, APPLICATION_SERVICE, DOMAIN_SERVICE), (path, source) -> !SourceRules.hasSectionComment(source));
    }

    @Test
    @DisplayName("등호 줄 아래에 제목이 있는 주석만 구역 주석으로 봄")
    void 구역_주석을_찾음() {
        assertThat(SourceRules.hasSectionComment("/* =====\n     * 1. 입력값 검증\n     * ===== */")).isTrue();
        assertThat(SourceRules.hasSectionComment("// 1. 입력값 검증\n/* 입력값 */")).isFalse();
    }

    /* ===== 값 복사 ===== */

    @Test
    @DisplayName("컨트롤러와 application service는 이름이 같은 칸을 하나씩 옮기지 않음 (MapperUtil.copyProperties를 씀)")
    void 값_복사() throws IOException {
        assertNone((path, source) -> isIn(path, APPLICATION_SERVICE, ADAPTER + "web/"), (path, source) -> SourceRules.hasSameNameSetter(source));
    }

    @Test
    @DisplayName("setter와 getter의 칸 이름이 같을 때만 찾음")
    void 값_복사를_찾음() {
        assertThat(SourceRules.hasSameNameSetter("output.setUserId(input.getUserId());")).isTrue();
        assertThat(SourceRules.hasSameNameSetter("output.setAccessToken(input.getToken());")).isFalse();
        assertThat(SourceRules.hasSameNameSetter("output.setUser(input.getUserId());")).isFalse();
        assertThat(SourceRules.hasSameNameSetter("// output.setUserId(input.getUserId());")).isFalse();
    }

    /* ===== 용어 ===== */

    @Test
    @DisplayName("소스와 테스트에 쓰지 않기로 한 말이 없음 (목록 = .claude/hooks/blocked-terms.json)")
    void 쓰지_않는_말() throws IOException {
        Map<String, Pattern> terms = new TreeMap<>();
        for (JsonNode term : new ObjectMapper().readTree(Path.of(".claude/hooks/blocked-terms.json").toFile()).path("terms")) {
            if ("all".equals(term.path("scope").asText())) {
                terms.put(term.path("term").asText(), Pattern.compile(term.path("pattern").asText()));
            }
        }
        assertThat(terms).isNotEmpty();

        List<String> found = new ArrayList<>();
        for (Path root : List.of(MAIN, Path.of("src/test/java"))) {
            for (Map.Entry<String, String> source : sources(root).entrySet()) {
                terms.forEach((term, pattern) -> {
                    if (pattern.matcher(source.getValue()).find()) {
                        found.add(source.getKey() + ": " + term);
                    }
                });
            }
        }
        assertThat(found).isEmpty();
    }
}
