package com.tradegene.api_gateway.architecture;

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
}
