package com.tradegene.api_gateway.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * 실제 소스(src/main)에 패키지 의존·코드 모양 규칙을 적용함.
 * 테스트 클래스(위반 고정 클래스 포함)는 DoNotIncludeTests로 제외함.
 *
 * allowEmptyShould(true)를 붙인 규칙:
 * 규칙이 보는 대상 클래스가 아직 없음 (폴더는 첫 클래스가 생길 때 만듦).
 * 대상 클래스가 0건이면 ArchUnit이 기본으로 실패시키므로, 대상이 비어 있는 동안만 0건을 허용하고
 * 대상 클래스가 생기면 allowEmptyShould(true)를 뗌 (빈 대상이 통과로 보이지 않게).
 * 규칙이 실제로 위반을 잡는지는 ArchitectureRuleSelfTest가 위반 고정 클래스로 계속 확인함.
 */
@AnalyzeClasses(packages = ArchitectureTest.BASE, importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    static final String BASE = "com.tradegene.api_gateway";

    // domain(service·dto)에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule domain은_infrastructure에_의존하지_않음 =
            ArchitectureRules.domainMustNotDependOnInfrastructure(BASE);

    @ArchTest
    static final ArchRule domain은_application_service와_ports_in에_의존하지_않음 =
            ArchitectureRules.domainMustNotDependOnApplicationServiceOrInboundPorts(BASE);

    // application(dto·ports.in·service)에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule application은_infrastructure에_의존하지_않음 =
            ArchitectureRules.applicationMustNotDependOnInfrastructure(BASE);

    // adapter.gateway에 필터 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule web_gateway_어댑터는_application_service에_직접_의존하지_않음 =
            ArchitectureRules.inboundAdaptersMustNotDependOnApplicationService(BASE);

    // commandservice.infrastructure.config에 클래스가 있어 대상이 0건이 되지 않으므로 allowEmptyShould를 쓰지 않음
    @ArchTest
    static final ArchRule commandservice_아래는_뼈대_패키지에만 =
            ArchitectureRules.commandServiceClassesMustResideInSkeleton(BASE);

    // 진입점(ApiGatewayApplication)이 늘 있어 대상이 0건이 되지 않으므로 allowEmptyShould를 쓰지 않음
    @ArchTest
    static final ArchRule 기준_패키지_바로_아래_exception_web_commandservice_아래에만 =
            ArchitectureRules.classesMustResideInRootSharedOrCommandService(BASE);

    // exception에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule exception과_web은_commandservice에_의존하지_않음 =
            ArchitectureRules.sharedPackagesMustNotDependOnCommandService(BASE);

    // DomainException이 반드시 있어야 하므로 0건을 허용하지 않음
    @ArchTest
    static final ArchRule 예외_클래스는_exception_패키지에만 =
            ArchitectureRules.throwablesMustResideInExceptionPackage(BASE);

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

    // application.dto·domain.dto에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule DTO와_model은_record가_아님 =
            ArchitectureRules.dtoAndModelClassesMustNotBeRecords(BASE);

    // 필드가 있는 클래스가 늘 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 필드_주입을_쓰지_않음 =
            ArchitectureRules.noFieldInjection(BASE);

    // application.service·domain.service·adapter.gateway에 static 아닌 필드가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule service와_adapter의_필드는_final =
            ArchitectureRules.serviceAndAdapterFieldsMustBeFinal(BASE);

    // 접미사를 정한 패키지(application.dto·ports.in·service, domain.dto·service)에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 패키지별_이름_접미사 =
            ArchitectureRules.classNamesMustMatchPackageSuffix(BASE);

    // application.ports.in에 UseCase가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 포트는_인터페이스 =
            ArchitectureRules.portsMustBeInterfaces(BASE);

    // 오류 코드 enum ErrorInfo가 반드시 있어야 하므로 0건을 허용하지 않음
    @ArchTest
    static final ArchRule ErrorInfo는_starter와_같은_모양 =
            ArchitectureRules.errorInfoMustHaveStarterShape(BASE);

    // 업무 예외 DomainException이 반드시 있어야 하므로 0건을 허용하지 않음
    @ArchTest
    static final ArchRule DomainException은_starter와_같은_모양 =
            ArchitectureRules.domainExceptionMustHaveStarterShape(BASE);

    // adapter.dto·application.dto에 Request·Response 클래스가 아직 없음
    @ArchTest
    static final ArchRule Request_Response는_snake_case =
            ArchitectureRules.requestResponseMustUseSnakeCase(BASE).allowEmptyShould(true);

    // ErrorDto가 늘 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule ErrorDto에는_JsonNaming을_붙이지_않음 =
            ArchitectureRules.errorDtoMustNotUseJsonNaming(BASE);

    @ArchTest
    static final ArchRule 표준_출력과_java_util_logging을_쓰지_않음 =
            ArchitectureRules.noStandardStreamsOrJavaUtilLogging(BASE);
}
