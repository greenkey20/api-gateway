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
                violation("application.service → Reader", "servicereader",
                        ArchitectureRules::applicationServicesMustNotUseReaderOrStore),
                violation("application.service → Store", "servicestore",
                        ArchitectureRules::applicationServicesMustNotUseReaderOrStore),
                violation("application.service → 엔티티", "servicemodel",
                        ArchitectureRules::applicationServicesMustNotUseEntities),
                violation("웹 어댑터 → Reader", "webreader",
                        ArchitectureRules::infrastructureMustNotUseReaderOrStore),
                violation("게이트웨이 어댑터 → Store", "gatewaystore",
                        ArchitectureRules::infrastructureMustNotUseReaderOrStore),
                violation("설정 클래스 → Reader", "configreader",
                        ArchitectureRules::infrastructureMustNotUseReaderOrStore),
                violation("포트를 구현하지 않는 ReaderImpl → Reader", "implreader",
                        ArchitectureRules::infrastructureMustNotUseReaderOrStore),
                violation("자기 포트가 아닌 Reader를 쓰는 StoreImpl", "otherport",
                        ArchitectureRules::infrastructureMustNotUseReaderOrStore),
                violation("domain.service의 @Transactional", "transactionaldomain",
                        ArchitectureRules::transactionsMustOnlyBeUsedInApplicationService),
                violation("어댑터 클래스의 @Transactional", "transactionaladapter",
                        ArchitectureRules::transactionsMustOnlyBeUsedInApplicationService),
                violation("domain.dto가 담은 엔티티 목록", "domaindtomodel",
                        ArchitectureRules::dtosMustNotDependOnDomainModel),
                violation("application.dto가 담은 엔티티", "appdtomodel",
                        ArchitectureRules::dtosMustNotDependOnDomainModel),
                violation("web 어댑터 → application.service", "webservice",
                        ArchitectureRules::inboundAdaptersMustNotDependOnApplicationService),
                violation("gateway 필터 → application.service", "gatewayservice",
                        ArchitectureRules::inboundAdaptersMustNotDependOnApplicationService),
                violation("뼈대 밖 패키지", "skeleton",
                        ArchitectureRules::commandServiceClassesMustResideInSkeleton),
                violation("commandservice 바로 아래 클래스", "csroot",
                        ArchitectureRules::commandServiceClassesMustResideInSkeleton),
                violation("commandservice와 공통 패키지 밖", "outside",
                        ArchitectureRules::classesMustResideInRootSharedOrCommandService),
                violation("exception → commandservice 의존", "sharedcs",
                        ArchitectureRules::sharedPackagesMustNotDependOnCommandService),
                violation("web → commandservice 의존", "sharedwebcs",
                        ArchitectureRules::sharedPackagesMustNotDependOnCommandService),
                violation("base → commandservice 의존", "sharedbasecs",
                        ArchitectureRules::sharedPackagesMustNotDependOnCommandService),
                violation("utils → commandservice 의존", "sharedutilscs",
                        ArchitectureRules::sharedPackagesMustNotDependOnCommandService),
                violation("domain.model에 둔 예외", "throwablemodel",
                        ArchitectureRules::throwablesMustResideInExceptionPackage),
                violation("기준 패키지 바로 아래 일반 클래스", "rootplain",
                        ArchitectureRules::rootClassesMustBeSpringBootApplication),
                violation("다른 tradegene 모듈 의존", "othermodule",
                        ArchitectureRules::mustNotDependOnOtherTradegeneModules),
                violation("jakarta.servlet 의존", "servlet",
                        ArchitectureRules::mustNotDependOnServlet),
                violation("javax.servlet 의존", "javaxservlet",
                        ArchitectureRules::mustNotDependOnServlet),
                violation("org.apache.catalina 의존", "catalina",
                        ArchitectureRules::mustNotDependOnServlet),
                violation("application.dto record", "recordappdto",
                        ArchitectureRules::recordsMustNotBeUsed),
                violation("domain.dto record", "recorddomaindto",
                        ArchitectureRules::recordsMustNotBeUsed),
                violation("adapter.dto record", "recordadapterdto",
                        ArchitectureRules::recordsMustNotBeUsed),
                violation("클래스 안쪽의 record", "recordnested",
                        ArchitectureRules::recordsMustNotBeUsed),
                violation("domain.model record", "recordmodel",
                        ArchitectureRules::recordsMustNotBeUsed),
                violation("@Autowired 필드 주입", "fieldautowired",
                        ArchitectureRules::noFieldInjection),
                violation("생성자 인자의 @Value", "valueconstructor",
                        ArchitectureRules::valuesMustBeInjectedIntoFields),
                violation("메서드 인자의 @Value", "valuemethod",
                        ArchitectureRules::valuesMustBeInjectedIntoFields),
                violation("비밀이 아닌 설정을 읽는 Environment", "environmentuse",
                        ArchitectureRules::environmentMustOnlyBeUsedForSecrets),
                violation("application.service final 아닌 필드", "nonfinalservice",
                        ArchitectureRules::serviceAndAdapterFieldsMustBeFinal),
                violation("adapter.proxy final 아닌 필드", "nonfinaladapter",
                        ArchitectureRules::serviceAndAdapterFieldsMustBeFinal),
                violation("application.service 이름 접미사", "namingservice",
                        ArchitectureRules::classNamesMustMatchPackageSuffix),
                violation("adapter.dto 이름 접미사", "namingadapterdto",
                        ArchitectureRules::classNamesMustMatchPackageSuffix),
                violation("클래스 포트", "portclass",
                        ArchitectureRules::portsMustBeInterfaces),
                violation("ErrorInfo 상수 이름", "errorinfoname",
                        ArchitectureRules::errorInfoMustHaveStarterShape),
                violation("ErrorInfo valueOfCode 없음", "errorinfolookup",
                        ArchitectureRules::errorInfoMustHaveStarterShape),
                violation("ErrorInfo 숫자 HTTP 상태", "errorinfostatus",
                        ArchitectureRules::errorInfoMustHaveStarterShape),
                violation("DomainException 상위 클래스가 RuntimeException 아님", "domainexceptionsuper",
                        ArchitectureRules::domainExceptionMustHaveStarterShape),
                violation("DomainException 생성자 2개", "domainexceptionctor",
                        ArchitectureRules::domainExceptionMustHaveStarterShape),
                violation("DomainException에 extraMessage 필드", "domainexceptionfield",
                        ArchitectureRules::domainExceptionMustHaveStarterShape),
                violation("Response에 @JsonNaming 없음", "snakecasemissing",
                        ArchitectureRules::requestResponseMustUseSnakeCase),
                violation("Response에 SnakeCase 아닌 @JsonNaming", "snakecasewrong",
                        ArchitectureRules::requestResponseMustUseSnakeCase),
                violation("ErrorDto에 @JsonNaming", "errordtonaming",
                        ArchitectureRules::errorDtoMustNotUseJsonNaming),
                violation("System.out 사용", "stdout",
                        ArchitectureRules::noStandardStreamsOrJavaUtilLogging),
                violation("java.util.logging 사용", "jul",
                        ArchitectureRules::noStandardStreamsOrJavaUtilLogging),
                violation("엔티티가 BaseEntity를 상속하지 않음", "entitynobase",
                        ArchitectureRules::entitiesMustExtendBaseEntity),
                violation("domain.model 밖에 둔 @Table 클래스", "tableoutside",
                        ArchitectureRules::tablesMustResideInDomainModel),
                violation("save의 인자가 2개", "storesaveargs",
                        ArchitectureRules::storeSaveMustTakeOnlyEntity),
                violation("save의 인자가 엔티티가 아님", "storesavetype",
                        ArchitectureRules::storeSaveMustTakeOnlyEntity),
                violation("StoreImpl의 _set 메서드", "storeimplset",
                        ArchitectureRules::databaseStoreImplMustOnlySave),
                violation("StoreImpl의 _check 메서드", "storeimplcheck",
                        ArchitectureRules::databaseStoreImplMustOnlySave),
                violation("StoreImpl의 _valid 메서드", "storeimplvalid",
                        ArchitectureRules::databaseStoreImplMustOnlySave),
                violation("StoreImpl의 save 안 setter 호출", "storeimplsetter",
                        ArchitectureRules::databaseStoreImplMustNotCallEntitySetters),
                violation("StoreImpl의 람다 안 setter 호출", "storeimplsetterlambda",
                        ArchitectureRules::databaseStoreImplMustNotCallEntitySetters),
                violation("StoreImpl의 setter 메서드 참조", "storeimplsetterreference",
                        ArchitectureRules::databaseStoreImplMustNotCallEntitySetters),
                violation("StoreImpl의 상속한 setter 호출", "storeimplsetterinherited",
                        ArchitectureRules::databaseStoreImplMustNotCallEntitySetters),
                violation("StoreImpl의 BaseEntity setter 호출", "storeimplsetterbase",
                        ArchitectureRules::databaseStoreImplMustNotCallEntitySetters),
                violation("StoreImpl의 DomainException", "storeimplexception",
                        ArchitectureRules::storeImplMustNotUseDomainException),
                violation("메모리 목록 StoreImpl의 DomainException", "storeimplexceptiongateway",
                        ArchitectureRules::storeImplMustNotUseDomainException),
                violation("StoreImpl의 람다 안 DomainException", "storeimplexceptionlambda",
                        ArchitectureRules::storeImplMustNotUseDomainException),
                violation("StoreImpl의 private 보조 메서드", "storeimplhelper",
                        ArchitectureRules::databaseStoreImplMustOnlyHavePortMethods),
                violation("StoreImpl의 포트에 없는 public 메서드", "storeimplextramethod",
                        ArchitectureRules::databaseStoreImplMustOnlyHavePortMethods),
                violation("ErrorInfo 위치", "misplacederrorinfo",
                        ArchitectureRules::wellKnownClassesMustResideInTheirPackage),
                violation("DomainException 위치", "misplaceddomainexception",
                        ArchitectureRules::wellKnownClassesMustResideInTheirPackage),
                violation("ErrorDto 위치", "misplacederrordto",
                        ArchitectureRules::wellKnownClassesMustResideInTheirPackage),
                violation("ApiResponse 위치", "misplacedapiresponse",
                        ArchitectureRules::wellKnownClassesMustResideInTheirPackage),
                violation("BaseEntity 위치", "misplacedbaseentity",
                        ArchitectureRules::wellKnownClassesMustResideInTheirPackage),
                violation("Code 위치", "misplacedcode",
                        ArchitectureRules::wellKnownClassesMustResideInTheirPackage),
                violation("중첩 Row에 @JsonNaming 없음", "snakecasenested",
                        ArchitectureRules::requestResponseMustUseSnakeCase),
                violation("Code의 public이 아닌 상수", "codeprivatefield",
                        ArchitectureRules::codeClassesMustOnlyHoldConstants),
                violation("Code의 static이 아닌 필드", "codeinstancefield",
                        ArchitectureRules::codeClassesMustOnlyHoldConstants),
                violation("Code의 final이 아닌 필드", "codenonfinalfield",
                        ArchitectureRules::codeClassesMustOnlyHoldConstants),
                violation("Code의 메서드", "codemethod",
                        ArchitectureRules::codeClassesMustOnlyHoldConstants),
                violation("domain.code의 enum", "codeenum",
                        ArchitectureRules::codeClassesMustOnlyHoldConstants),
                violation("UseCase를 구현하지 않는 서비스", "servicenousecase",
                        ArchitectureRules::applicationServicesMustImplementInboundPort),
                violation("application.service에 @Component", "servicecomponent",
                        ArchitectureRules::applicationServicesMustBeAnnotatedWithService),
                violation("domain.service에 @Service", "domainserviceservice",
                        ArchitectureRules::domainServicesMustBeAnnotatedWithComponent),
                violation("Mono를 돌려주지 않는 웹 어댑터", "webnotmono",
                        ArchitectureRules::webHandlersMustReturnMono),
                violation("정한 곳 밖의 jjwt", "jwtlibrary",
                        ArchitectureRules::jwtLibrariesMustOnlyBeUsedInDomainServiceAndConfig),
                violation("생성자 인자의 @Qualifier", "qualifier",
                        ArchitectureRules::qualifierMustNotBeUsed),
                violation("ApplicationRunner 구현", "applicationrunner",
                        ArchitectureRules::runnersMustNotBeUsed),
                violation("CommandLineRunner 구현", "commandlinerunner",
                        ArchitectureRules::runnersMustNotBeUsed),
                violation("_로 시작하지 않는 private 메서드", "privatemethodname",
                        ArchitectureRules::privateMethodsMustStartWithUnderscore),
                violation("MapperUtil 밖의 BeanUtils", "beanutils",
                        ArchitectureRules::beanUtilsMustOnlyBeUsedInMapperUtil),
                violation("정한 곳 밖의 nimbus-jose-jwt", "joselibrary",
                        ArchitectureRules::jwtLibrariesMustOnlyBeUsedInDomainServiceAndConfig));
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
                Named.of("application.service → Reader·Store 금지",
                        (Function<String, ArchRule>) ArchitectureRules::applicationServicesMustNotUseReaderOrStore),
                Named.of("application.service → 엔티티 금지",
                        (Function<String, ArchRule>) ArchitectureRules::applicationServicesMustNotUseEntities),
                Named.of("어댑터·설정 → Reader·Store 금지",
                        (Function<String, ArchRule>) ArchitectureRules::infrastructureMustNotUseReaderOrStore),
                Named.of("@Transactional은 application.service에만",
                        (Function<String, ArchRule>) ArchitectureRules::transactionsMustOnlyBeUsedInApplicationService),
                Named.of("DTO → domain.model 금지",
                        (Function<String, ArchRule>) ArchitectureRules::dtosMustNotDependOnDomainModel),
                Named.of("web·gateway → application.service 금지",
                        (Function<String, ArchRule>) ArchitectureRules::inboundAdaptersMustNotDependOnApplicationService),
                Named.of("뼈대 패키지만",
                        (Function<String, ArchRule>) ArchitectureRules::commandServiceClassesMustResideInSkeleton),
                Named.of("기준 패키지 바로 아래, 공통 패키지, commandservice만",
                        (Function<String, ArchRule>) ArchitectureRules::classesMustResideInRootSharedOrCommandService),
                Named.of("공통 패키지 → commandservice 금지",
                        (Function<String, ArchRule>) ArchitectureRules::sharedPackagesMustNotDependOnCommandService),
                Named.of("예외는 exception에만",
                        (Function<String, ArchRule>) ArchitectureRules::throwablesMustResideInExceptionPackage),
                Named.of("다른 tradegene 모듈 금지",
                        (Function<String, ArchRule>) ArchitectureRules::mustNotDependOnOtherTradegeneModules),
                Named.of("서블릿 금지",
                        (Function<String, ArchRule>) ArchitectureRules::mustNotDependOnServlet),
                Named.of("record 금지",
                        (Function<String, ArchRule>) ArchitectureRules::recordsMustNotBeUsed),
                Named.of("필드 주입 금지",
                        (Function<String, ArchRule>) ArchitectureRules::noFieldInjection),
                Named.of("@Value는 필드에만",
                        (Function<String, ArchRule>) ArchitectureRules::valuesMustBeInjectedIntoFields),
                Named.of("Environment는 비밀을 읽는 설정에서만",
                        (Function<String, ArchRule>) ArchitectureRules::environmentMustOnlyBeUsedForSecrets),
                Named.of("service·adapter 필드는 @Value 말고는 final",
                        (Function<String, ArchRule>) ArchitectureRules::serviceAndAdapterFieldsMustBeFinal),
                Named.of("패키지별 이름 접미사",
                        (Function<String, ArchRule>) ArchitectureRules::classNamesMustMatchPackageSuffix),
                Named.of("포트는 인터페이스",
                        (Function<String, ArchRule>) ArchitectureRules::portsMustBeInterfaces),
                Named.of("ErrorInfo 모양",
                        (Function<String, ArchRule>) ArchitectureRules::errorInfoMustHaveStarterShape),
                Named.of("DomainException 모양",
                        (Function<String, ArchRule>) ArchitectureRules::domainExceptionMustHaveStarterShape),
                Named.of("Request·Response snake_case",
                        (Function<String, ArchRule>) ArchitectureRules::requestResponseMustUseSnakeCase),
                Named.of("ErrorDto @JsonNaming 금지",
                        (Function<String, ArchRule>) ArchitectureRules::errorDtoMustNotUseJsonNaming),
                Named.of("표준 출력·java.util.logging 금지",
                        (Function<String, ArchRule>) ArchitectureRules::noStandardStreamsOrJavaUtilLogging),
                Named.of("엔티티는 BaseEntity 상속",
                        (Function<String, ArchRule>) ArchitectureRules::entitiesMustExtendBaseEntity),
                Named.of("@Table은 domain.model에만",
                        (Function<String, ArchRule>) ArchitectureRules::tablesMustResideInDomainModel),
                Named.of("Store의 save는 엔티티 하나",
                        (Function<String, ArchRule>) ArchitectureRules::storeSaveMustTakeOnlyEntity),
                Named.of("StoreImpl은 저장만",
                        (Function<String, ArchRule>) ArchitectureRules::databaseStoreImplMustOnlySave),
                Named.of("StoreImpl은 엔티티 값을 바꾸지 않음",
                        (Function<String, ArchRule>) ArchitectureRules::databaseStoreImplMustNotCallEntitySetters),
                Named.of("StoreImpl은 DomainException을 쓰지 않음",
                        (Function<String, ArchRule>) ArchitectureRules::storeImplMustNotUseDomainException),
                Named.of("StoreImpl에는 포트 메서드만",
                        (Function<String, ArchRule>) ArchitectureRules::databaseStoreImplMustOnlyHavePortMethods),
                Named.of("공통 클래스의 위치",
                        (Function<String, ArchRule>) ArchitectureRules::wellKnownClassesMustResideInTheirPackage),
                Named.of("domain.code는 상수만",
                        (Function<String, ArchRule>) ArchitectureRules::codeClassesMustOnlyHoldConstants),
                Named.of("서비스는 UseCase 구현",
                        (Function<String, ArchRule>) ArchitectureRules::applicationServicesMustImplementInboundPort),
                Named.of("application.service는 @Service",
                        (Function<String, ArchRule>) ArchitectureRules::applicationServicesMustBeAnnotatedWithService),
                Named.of("domain.service는 @Component",
                        (Function<String, ArchRule>) ArchitectureRules::domainServicesMustBeAnnotatedWithComponent),
                Named.of("웹 어댑터 반환 Mono",
                        (Function<String, ArchRule>) ArchitectureRules::webHandlersMustReturnMono),
                Named.of("@Qualifier 금지",
                        (Function<String, ArchRule>) ArchitectureRules::qualifierMustNotBeUsed),
                Named.of("ApplicationRunner 금지",
                        (Function<String, ArchRule>) ArchitectureRules::runnersMustNotBeUsed),
                Named.of("private 메서드 이름",
                        (Function<String, ArchRule>) ArchitectureRules::privateMethodsMustStartWithUnderscore),
                Named.of("BeanUtils 위치",
                        (Function<String, ArchRule>) ArchitectureRules::beanUtilsMustOnlyBeUsedInMapperUtil),
                Named.of("JWT 라이브러리 위치",
                        (Function<String, ArchRule>) ArchitectureRules::jwtLibrariesMustOnlyBeUsedInDomainServiceAndConfig));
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
