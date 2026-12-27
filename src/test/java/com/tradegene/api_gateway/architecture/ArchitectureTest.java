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

    // application.service에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule application_service는_Reader와_Store를_쓰지_않음 =
            ArchitectureRules.applicationServicesMustNotUseReaderOrStore(BASE);

    @ArchTest
    static final ArchRule application_service는_엔티티를_쓰지_않음 =
            ArchitectureRules.applicationServicesMustNotUseEntities(BASE);

    // infrastructure에 어댑터와 설정 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 어댑터와_설정은_Reader와_Store를_직접_쓰지_않음 =
            ArchitectureRules.infrastructureMustNotUseReaderOrStore(BASE);

    @ArchTest
    static final ArchRule Transactional은_application_service에만 =
            ArchitectureRules.transactionsMustOnlyBeUsedInApplicationService(BASE);

    // domain.dto·application.dto에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule DTO는_domain_model에_의존하지_않음 =
            ArchitectureRules.dtosMustNotDependOnDomainModel(BASE);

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
    static final ArchRule 기준_패키지_바로_아래_공통_패키지_commandservice_아래에만 =
            ArchitectureRules.classesMustResideInRootSharedOrCommandService(BASE);

    // exception과 web에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 공통_패키지는_commandservice에_의존하지_않음 =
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

    @ArchTest
    static final ArchRule record를_쓰지_않음 =
            ArchitectureRules.recordsMustNotBeUsed(BASE);

    // 필드가 있는 클래스가 늘 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 필드_주입을_쓰지_않음 =
            ArchitectureRules.noFieldInjection(BASE);

    @ArchTest
    static final ArchRule 설정_값은_필드로_받음 =
            ArchitectureRules.valuesMustBeInjectedIntoFields(BASE);

    @ArchTest
    static final ArchRule Environment는_비밀을_읽는_설정에서만 =
            ArchitectureRules.environmentMustOnlyBeUsedForSecrets(BASE);

    // application.service·domain.service·adapter.gateway에 static 아닌 필드가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule service와_adapter의_필드는_설정_값_말고는_final =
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

    // adapter.dto·application.dto에 Request·Response 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule Request_Response는_snake_case =
            ArchitectureRules.requestResponseMustUseSnakeCase(BASE);

    // ErrorDto가 늘 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule ErrorDto에는_JsonNaming을_붙이지_않음 =
            ArchitectureRules.errorDtoMustNotUseJsonNaming(BASE);

    @ArchTest
    static final ArchRule 표준_출력과_java_util_logging을_쓰지_않음 =
            ArchitectureRules.noStandardStreamsOrJavaUtilLogging(BASE);

    // API 목록의 엔티티 Api가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 엔티티는_BaseEntity를_상속함 =
            ArchitectureRules.entitiesMustExtendBaseEntity(BASE);

    // Api에 @Table이 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 표에_대응하는_클래스는_domain_model에만 =
            ArchitectureRules.tablesMustResideInDomainModel(BASE);

    // ApiStore에 save가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule Store의_save는_엔티티_하나만_받음 =
            ArchitectureRules.storeSaveMustTakeOnlyEntity(BASE);

    // ApiStoreImpl에 메서드가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule DB용_StoreImpl은_저장만_함 =
            ArchitectureRules.databaseStoreImplMustOnlySave(BASE);

    @ArchTest
    static final ArchRule DB용_StoreImpl은_엔티티_값을_바꾸지_않음 =
            ArchitectureRules.databaseStoreImplMustNotCallEntitySetters(BASE);

    @ArchTest
    static final ArchRule StoreImpl은_DomainException을_쓰지_않음 =
            ArchitectureRules.storeImplMustNotUseDomainException(BASE);

    // ApiStoreImpl에 save가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule DB용_StoreImpl에는_포트_메서드만 =
            ArchitectureRules.databaseStoreImplMustOnlyHavePortMethods(BASE);

    // ErrorInfo 등이 늘 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 공통_클래스는_정한_패키지에만 =
            ArchitectureRules.wellKnownClassesMustResideInTheirPackage(BASE);

    // Code가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule domain_code는_상수만 =
            ArchitectureRules.codeClassesMustOnlyHoldConstants(BASE);

    // application.service에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 서비스는_ports_in을_구현함 =
            ArchitectureRules.applicationServicesMustImplementInboundPort(BASE);

    @ArchTest
    static final ArchRule application_service는_Service_애너테이션 =
            ArchitectureRules.applicationServicesMustBeAnnotatedWithService(BASE);

    // domain.service에 클래스가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule domain_service는_Component_애너테이션 =
            ArchitectureRules.domainServicesMustBeAnnotatedWithComponent(BASE);

    // UserController에 요청을 받는 메서드가 있어 대상이 0건이 아님
    @ArchTest
    static final ArchRule 웹_어댑터는_Mono를_돌려줌 =
            ArchitectureRules.webHandlersMustReturnMono(BASE);

    @ArchTest
    static final ArchRule JWT_라이브러리는_domain_service와_config에서만 =
            ArchitectureRules.jwtLibrariesMustOnlyBeUsedInDomainServiceAndConfig(BASE);

    @ArchTest
    static final ArchRule Qualifier를_쓰지_않음 =
            ArchitectureRules.qualifierMustNotBeUsed(BASE);

    @ArchTest
    static final ArchRule Runner를_쓰지_않음 =
            ArchitectureRules.runnersMustNotBeUsed(BASE);

    @ArchTest
    static final ArchRule private_메서드는_밑줄로_시작 =
            ArchitectureRules.privateMethodsMustStartWithUnderscore(BASE);

    @ArchTest
    static final ArchRule BeanUtils는_MapperUtil에서만 =
            ArchitectureRules.beanUtilsMustOnlyBeUsedInMapperUtil(BASE);
}
