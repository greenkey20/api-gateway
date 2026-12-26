package com.tradegene.api_gateway.architecture;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 컴파일하면 남지 않는 작성 모양을 소스 글자로 확인하는 규칙 모음. 주석과 문자열 안은 코드로 보지 않음.
 * 실제 소스에 적용하는 테스트와 규칙 자체 테스트는 SourceRuleTest에 있음.
 */
public final class SourceRules {

    // 문자열이나 문자 값, 또는 주석. 문자열 안의 //를 주석으로 보지 않게 함께 찾음
    private static final Pattern LITERAL_OR_COMMENT = Pattern.compile(
            "(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')|/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);

    private static final Pattern TYPE_DECLARATION = Pattern.compile(
            "\\s*(@[\\w.]+\\s*(\\((?:[^()]|\\([^()]*\\))*\\))?\\s*)*((public|protected|private|static|final|abstract)\\s+)*"
                    + "(class|interface|enum|@interface)\\s");

    // 애너테이션, 제한자, 제네릭, 반환 형, 이름, 여는 괄호 순서.
    // 제한자가 없는 생성자(enum 등)는 enum 값과 구분하려고 "이름(형 이름, …) {" 모양까지 봄
    private static final Pattern METHOD_DECLARATION = Pattern.compile(
            "\\s*(@[\\w.]++\\s*(\\((?:[^()]|\\([^()]*\\))*\\))?\\s*)*"
                    + "((public|protected|private|static|final|abstract|default|synchronized|@[\\w.]++)\\s+)*(<[^(){};=]+>\\s*)?"
                    + "((?!(?:return|throw|new|else|assert|yield)\\b)[\\w.]+(<[^(){};=]*>)?(\\[])*\\s+\\w+\\s*\\("
                    + "|[A-Z]\\w*\\s*\\((\\s*|[^()\"]*[\\w>\\].]\\s+\\w+\\s*)\\)\\s*(throws\\s[\\w.,\\s]+)?\\{)");

    private static final Pattern BLANK_LINE = Pattern.compile("\\r?\\n[ \\t]*\\r?\\n");

    private static final Pattern INSTANCEOF_VARIABLE =
            Pattern.compile("\\binstanceof\\s+(final\\s+)?[\\w.]+(<[^>]*>)?(\\[])*\\s+[A-Za-z_]");

    private static final Pattern ARROW_CASE = Pattern.compile("\\b(case\\b[^:;{}]*|default\\s*)->");

    private static final Pattern SINGLE_IMPORT = Pattern.compile("(?m)^import\\s+([\\w.]+)\\.\\w+;");

    private static final Pattern SECTION_COMMENT = Pattern.compile("/\\* =+\\s*\\n\\s*\\* \\S");

    private static final Pattern SAME_NAME_SETTER = Pattern.compile("\\.set(\\w+)\\(\\s*\\w+\\.get\\1\\(\\)\\s*\\)");

    private SourceRules() {
    }

    /** 주석은 빈칸으로, 문자열은 ""로 바꾼 소스. */
    static String code(String source) {
        return LITERAL_OR_COMMENT.matcher(source)
                .replaceAll(match -> Matcher.quoteReplacement(match.group(1) == null ? " " : "\"\""));
    }

    /**
     * 직접 쓴 생성자가 있는지. 빈 public 생성자나 필드를 모두 받는 생성자는 컴파일하면 자동으로 만든 것과 같아 소스를 봄.
     */
    static boolean declaresConstructor(String source, String className) {
        return Pattern.compile("(?<![\\w$.])(?<!\\bnew\\s{1,100})" + className + "\\s*\\(").matcher(code(source)).find();
    }

    /** 클래스, 인터페이스, enum, 메서드 선언이 아닌 곳(필드)에 Javadoc이 있는지. */
    static boolean hasFieldJavadoc(String source) {
        Matcher matcher = LITERAL_OR_COMMENT.matcher(source);
        while (matcher.find()) {
            if (matcher.group(1) == null && matcher.group().startsWith("/**")) {
                String next = code(source.substring(matcher.end()));
                if (!TYPE_DECLARATION.matcher(next).lookingAt() && !METHOD_DECLARATION.matcher(next).lookingAt()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 메서드 선언 바로 위의 설명을 // 주석으로 적었는지. 코드 뒤에 붙은 주석과 빈 줄로 떨어진 주석은 보지 않음. */
    static boolean hasMethodLineComment(String source) {
        Matcher matcher = LITERAL_OR_COMMENT.matcher(source);
        while (matcher.find()) {
            if (matcher.group(1) == null && matcher.group().startsWith("//")
                    && source.substring(source.lastIndexOf('\n', matcher.start()) + 1, matcher.start()).isBlank()) {
                String next = source.substring(matcher.end());
                if (!BLANK_LINE.matcher(next).lookingAt() && METHOD_DECLARATION.matcher(code(next)).lookingAt()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** instanceof 안에서 변수를 선언했는지. */
    static boolean hasInstanceofVariable(String source) {
        return INSTANCEOF_VARIABLE.matcher(code(source)).find();
    }

    /** case … -> 모양의 switch를 썼는지. */
    static boolean hasArrowSwitch(String source) {
        return ARROW_CASE.matcher(code(source)).find();
    }

    /** 한 패키지에서 5개 이상을 하나씩 가져왔는지 (static import는 보지 않음). */
    static boolean hasManySingleImports(String source) {
        Map<String, Integer> counts = new HashMap<>();
        Matcher matcher = SINGLE_IMPORT.matcher(code(source));
        while (matcher.find()) {
            counts.merge(matcher.group(1), 1, Integer::sum);
        }
        return counts.values().stream().anyMatch(count -> count >= 5);
    }

    /** 구역 주석(등호 줄 아래에 제목)이 하나라도 있는지. */
    static boolean hasSectionComment(String source) {
        return SECTION_COMMENT.matcher(source).find();
    }

    /** 이름이 같은 칸을 b.setX(a.getX())로 하나씩 옮기는지. */
    static boolean hasSameNameSetter(String source) {
        return SAME_NAME_SETTER.matcher(code(source)).find();
    }
}
