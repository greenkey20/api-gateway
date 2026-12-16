package com.tradegene.api_gateway.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.springframework.boot.autoconfigure.SpringBootApplication;

import com.tngtech.archunit.lang.ArchRule;

/**
 * 패키지 의존 규칙 모음.
 * 기준 패키지를 인자로 받아 규칙을 만듦 → 본 테스트(ArchitectureTest)은 실제 패키지에,
 * 자체 테스트(ArchitectureRuleSelfTest)은 위반 고정 클래스 패키지에 같은 규칙을 적용함.
 */
public final class ArchitectureRules {

    private ArchitectureRules() {
    }

    private static String cs(String base) {
        return base + ".commandservice";
    }

    /** domain → infrastructure 금지. */
    public static ArchRule domainMustNotDependOnInfrastructure(String base) {
        return noClasses().that().resideInAPackage(cs(base) + ".domain..")
                .should().dependOnClassesThat().resideInAPackage(cs(base) + ".infrastructure..")
                .because("domain은 infrastructure에 의존하지 않음");
    }

    /** domain → application.service·application.ports.in 금지 (application.dto·ports.out은 허용). */
    public static ArchRule domainMustNotDependOnApplicationServiceOrInboundPorts(String base) {
        return noClasses().that().resideInAPackage(cs(base) + ".domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        cs(base) + ".application.service..",
                        cs(base) + ".application.ports.in..")
                .because("domain은 application.dto·application.ports.out·domain만 참조함");
    }

    /** application → infrastructure 금지. */
    public static ArchRule applicationMustNotDependOnInfrastructure(String base) {
        return noClasses().that().resideInAPackage(cs(base) + ".application..")
                .should().dependOnClassesThat().resideInAPackage(cs(base) + ".infrastructure..")
                .because("application은 포트로만 바깥과 연결함");
    }

    /** 들어오는 어댑터(web·gateway) → application.service 직접 의존 금지. */
    public static ArchRule inboundAdaptersMustNotDependOnApplicationService(String base) {
        return noClasses().that().resideInAnyPackage(
                        cs(base) + ".infrastructure.adapter.web..",
                        cs(base) + ".infrastructure.adapter.gateway..")
                .should().dependOnClassesThat().resideInAPackage(cs(base) + ".application.service..")
                .because("웹 어댑터·게이트웨이 필터는 application.ports.in(UseCase)으로만 부름");
    }

    /** commandservice 아래 클래스는 뼈대 패키지에만 둠. */
    public static ArchRule commandServiceClassesMustResideInSkeleton(String base) {
        String c = cs(base);
        return classes().that().resideInAPackage(c + "..")
                .should().resideInAnyPackage(
                        c + ".application.dto..",
                        c + ".application.service..",
                        c + ".application.ports.in..",
                        c + ".application.ports.out..",
                        c + ".domain.code..",
                        c + ".domain.dto..",
                        c + ".domain.model..",
                        c + ".domain.service..",
                        c + ".infrastructure.config..",
                        c + ".infrastructure.adapter.web..",
                        c + ".infrastructure.adapter.gateway..",
                        c + ".infrastructure.adapter.proxy..",
                        c + ".infrastructure.adapter.database..",
                        c + ".infrastructure.adapter.messaging.in..",
                        c + ".infrastructure.adapter.messaging.out..",
                        c + ".infrastructure.adapter.dto..")
                .because("패키지 뼈대는 command 모듈 표준을 따름");
    }

    /**
     * 기준 패키지 아래 클래스는 기준 패키지 바로 아래(진입점) 또는 commandservice 아래에만 둠.
     * commandservice 밖에 둔 클래스가 계층 규칙을 빠져나가지 못하게 함.
     */
    public static ArchRule classesMustResideInRootOrCommandService(String base) {
        return classes().that().resideInAPackage(base + "..")
                .should().resideInAnyPackage(base, cs(base) + "..")
                .because("계층 규칙은 commandservice 아래에만 걸리므로 그 밖에 클래스를 두지 않음 (진입점 제외)");
    }

    /**
     * 기준 패키지 바로 아래(하위 패키지 제외) 클래스는 @SpringBootApplication이 붙어 있어야 함.
     * 진입점 위치를 빌려 일반 클래스를 두어 계층 규칙을 빠져나가지 못하게 함.
     */
    public static ArchRule rootClassesMustBeSpringBootApplication(String base) {
        return classes().that().resideInAPackage(base)
                .should().beAnnotatedWith(SpringBootApplication.class)
                .because("기준 패키지 바로 아래에는 애플리케이션 진입점만 둠");
    }

    /** com.tradegene 아래 다른 모듈(tradegene-starter 등) 의존 금지. */
    public static ArchRule mustNotDependOnOtherTradegeneModules(String base) {
        return noClasses().that().resideInAPackage(base + "..")
                .should().dependOnClassesThat(
                        resideInAPackage("com.tradegene..").and(not(resideInAPackage(base + ".."))))
                .because("tradegene-starter 등 다른 모듈을 쓰지 않음");
    }

    /** 서블릿·Tomcat·Spring MVC·Boot 서블릿 지원 의존 금지. */
    public static ArchRule mustNotDependOnServlet(String base) {
        return noClasses().that().resideInAPackage(base + "..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "jakarta.servlet..",
                        "javax.servlet..",
                        "org.apache.catalina..",
                        "org.springframework.web.servlet..",
                        "org.springframework.boot.web.servlet..")
                .because("WebFlux 전용 모듈임");
    }
}
