package com.tradegene.api_gateway.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * 실제 소스(src/main)에 패키지 의존 규칙을 적용함.
 * 테스트 클래스(위반 고정 클래스 포함)는 DoNotIncludeTests로 제외함.
 *
 * allowEmptyShould(true)를 붙인 규칙:
 * commandservice 아래 계층 패키지에 아직 클래스가 없음 (폴더는 첫 클래스가 생길 때 만듦).
 * 대상 클래스가 0건이면 ArchUnit이 기본으로 실패시키므로, 빈 골격 단계에서만 0건을 허용함.
 * 규칙이 실제로 위반을 잡는지는 ArchitectureRuleSelfTest가 위반 고정 클래스로 계속 확인함.
 */
@AnalyzeClasses(packages = ArchitectureTest.BASE, importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    static final String BASE = "com.tradegene.api_gateway";

    @ArchTest
    static final ArchRule domain은_infrastructure에_의존하지_않음 =
            ArchitectureRules.domainMustNotDependOnInfrastructure(BASE).allowEmptyShould(true);

    @ArchTest
    static final ArchRule domain은_application_service와_ports_in에_의존하지_않음 =
            ArchitectureRules.domainMustNotDependOnApplicationServiceOrInboundPorts(BASE).allowEmptyShould(true);

    @ArchTest
    static final ArchRule application은_infrastructure에_의존하지_않음 =
            ArchitectureRules.applicationMustNotDependOnInfrastructure(BASE).allowEmptyShould(true);

    @ArchTest
    static final ArchRule web_gateway_어댑터는_application_service에_직접_의존하지_않음 =
            ArchitectureRules.inboundAdaptersMustNotDependOnApplicationService(BASE).allowEmptyShould(true);

    @ArchTest
    static final ArchRule commandservice_아래는_뼈대_패키지에만 =
            ArchitectureRules.commandServiceClassesMustResideInSkeleton(BASE).allowEmptyShould(true);

    // 진입점(ApiGatewayApplication)이 늘 있어 대상이 0건이 되지 않으므로 allowEmptyShould를 쓰지 않음
    @ArchTest
    static final ArchRule 기준_패키지_바로_아래_또는_commandservice_아래에만 =
            ArchitectureRules.classesMustResideInRootOrCommandService(BASE);

    // 진입점(ApiGatewayApplication)이 늘 있어 대상이 0건이 되지 않으므로 allowEmptyShould를 쓰지 않음
    @ArchTest
    static final ArchRule 기준_패키지_바로_아래는_SpringBootApplication만 =
            ArchitectureRules.rootClassesMustBeSpringBootApplication(BASE);

    @ArchTest
    static final ArchRule 다른_tradegene_모듈에_의존하지_않음 =
            ArchitectureRules.mustNotDependOnOtherTradegeneModules(BASE);

    @ArchTest
    static final ArchRule 서블릿에_의존하지_않음 =
            ArchitectureRules.mustNotDependOnServlet(BASE);
}
