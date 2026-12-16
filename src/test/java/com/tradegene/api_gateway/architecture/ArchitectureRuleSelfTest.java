package com.tradegene.api_gateway.architecture;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;

/**
 * 규칙 자체 테스트.
 * src/test의 위반 고정 클래스(archfixture)에 규칙을 적용해 규칙이 실제로 위반을 잡는지 확인함.
 * 규칙이 비어 있거나 조건이 틀려 항상 통과하는 상태를 막기 위함.
 */
class ArchitectureRuleSelfTest {

    private static final String FIXTURE = "com.tradegene.api_gateway.archfixture";

    private static JavaClasses importFixture(String... packages) {
        return new ClassFileImporter().importPackages(packages);
    }

    private static Arguments violation(String name, String fixtureCase, Function<String, ArchRule> rule) {
        return Arguments.of(Named.of(name, fixtureCase), rule);
    }

    static Stream<Arguments> violations() {
        return Stream.of(
                violation("domain → infrastructure", "domaininfra",
                        ArchitectureRules::domainMustNotDependOnInfrastructure),
                violation("domain → application.service", "domainapp",
                        ArchitectureRules::domainMustNotDependOnApplicationServiceOrInboundPorts),
                violation("domain → application.ports.in", "domaininport",
                        ArchitectureRules::domainMustNotDependOnApplicationServiceOrInboundPorts),
                violation("application → infrastructure", "appinfra",
                        ArchitectureRules::applicationMustNotDependOnInfrastructure),
                violation("web 어댑터 → application.service", "webservice",
                        ArchitectureRules::inboundAdaptersMustNotDependOnApplicationService),
                violation("gateway 필터 → application.service", "gatewayservice",
                        ArchitectureRules::inboundAdaptersMustNotDependOnApplicationService),
                violation("뼈대 밖 패키지", "skeleton",
                        ArchitectureRules::commandServiceClassesMustResideInSkeleton),
                violation("commandservice 바로 아래 클래스", "csroot",
                        ArchitectureRules::commandServiceClassesMustResideInSkeleton),
                violation("commandservice 밖 패키지", "outside",
                        ArchitectureRules::classesMustResideInRootOrCommandService),
                violation("기준 패키지 바로 아래 일반 클래스", "rootplain",
                        ArchitectureRules::rootClassesMustBeSpringBootApplication),
                violation("다른 tradegene 모듈 의존", "othermodule",
                        ArchitectureRules::mustNotDependOnOtherTradegeneModules),
                violation("jakarta.servlet 의존", "servlet",
                        ArchitectureRules::mustNotDependOnServlet),
                violation("javax.servlet 의존", "javaxservlet",
                        ArchitectureRules::mustNotDependOnServlet),
                violation("org.apache.catalina 의존", "catalina",
                        ArchitectureRules::mustNotDependOnServlet));
    }

    @ParameterizedTest(name = "{0} 위반을 규칙이 잡음")
    @MethodSource("violations")
    @DisplayName("위반 고정 클래스에 규칙을 적용하면 실패함")
    void 위반을_잡음(String fixtureCase, Function<String, ArchRule> rule) {
        String base = FIXTURE + "." + fixtureCase;
        // 다른 모듈 의존 사례는 기준 패키지 밖 대상 클래스(foreignmodule)도 함께 읽음
        JavaClasses classes = importFixture(base, FIXTURE + ".foreignmodule");

        // 대상 0건 실패(failed to check any classes)와 구분하려고 위반 메시지까지 확인함
        assertThatThrownBy(() -> rule.apply(base).check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("was violated");
    }

    static Stream<Named<Function<String, ArchRule>>> allRules() {
        return Stream.of(
                Named.of("domain → infrastructure 금지",
                        (Function<String, ArchRule>) ArchitectureRules::domainMustNotDependOnInfrastructure),
                Named.of("domain → application.service·ports.in 금지",
                        (Function<String, ArchRule>) ArchitectureRules::domainMustNotDependOnApplicationServiceOrInboundPorts),
                Named.of("application → infrastructure 금지",
                        (Function<String, ArchRule>) ArchitectureRules::applicationMustNotDependOnInfrastructure),
                Named.of("web·gateway → application.service 금지",
                        (Function<String, ArchRule>) ArchitectureRules::inboundAdaptersMustNotDependOnApplicationService),
                Named.of("뼈대 패키지만",
                        (Function<String, ArchRule>) ArchitectureRules::commandServiceClassesMustResideInSkeleton),
                Named.of("기준 패키지 바로 아래·commandservice만",
                        (Function<String, ArchRule>) ArchitectureRules::classesMustResideInRootOrCommandService),
                Named.of("다른 tradegene 모듈 금지",
                        (Function<String, ArchRule>) ArchitectureRules::mustNotDependOnOtherTradegeneModules),
                Named.of("서블릿 금지",
                        (Function<String, ArchRule>) ArchitectureRules::mustNotDependOnServlet));
    }

    @ParameterizedTest(name = "{0} 규칙은 허용 의존을 위반으로 보지 않음")
    @MethodSource("allRules")
    @DisplayName("규칙을 지키는 고정 클래스에 규칙을 적용하면 통과함")
    void 허용_의존은_통과(Function<String, ArchRule> rule) {
        String base = FIXTURE + ".compliant";
        JavaClasses classes = importFixture(base);

        assertThatCode(() -> rule.apply(base).check(classes)).doesNotThrowAnyException();
    }
}
