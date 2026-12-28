package com.tradegene.api_gateway.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.env.Environment;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMapping;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaEnumConstant;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.GeneralCodingRules;

import reactor.core.publisher.Mono;

/**
 * 패키지 의존·코드 모양 규칙 모음.
 * 기준 패키지를 인자로 받아 규칙을 만듦 → 본 테스트(ArchitectureTest)은 실제 패키지에,
 * 자체 테스트(ArchitectureRuleSelfTest)은 위반 고정 클래스 패키지에 같은 규칙을 적용함.
 */
public final class ArchitectureRules {

    private ArchitectureRules() {
    }

    private static String cs(String base) {
        return base + ".commandservice";
    }

    private static String ex(String base) {
        return base + ".exception";
    }

    private static String web(String base) {
        return base + ".web";
    }

    private static String entityBase(String base) {
        return base + ".base";
    }

    private static String utils(String base) {
        return base + ".utils";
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

    /** application.service → ports.out의 Reader·Store 금지. */
    public static ArchRule applicationServicesMustNotUseReaderOrStore(String base) {
        return noClasses().that().resideInAPackage(cs(base) + ".application.service..")
                .should().dependOnClassesThat(resideInAPackage(cs(base) + ".application.ports.out..")
                        .and(simpleNameEndingWith("Reader").or(simpleNameEndingWith("Store"))))
                .because("조회와 저장은 도메인 서비스가 하고 application service는 도메인 서비스를 부름 (기존 서비스와 같은 역할)");
    }

    /** application.service → domain.model 금지. */
    public static ArchRule applicationServicesMustNotUseEntities(String base) {
        return noClasses().that().resideInAPackage(cs(base) + ".application.service..")
                .should().dependOnClassesThat().resideInAPackage(cs(base) + ".domain.model..")
                .because("엔티티는 도메인 서비스 안에서만 다루고 application service는 DTO로 주고받음 (기존 서비스와 같은 모양)");
    }

    /**
     * 어댑터와 설정 클래스 → ports.out의 Reader·Store 금지.
     * 구현 클래스는 자기가 구현한 포트만 쓸 수 있고, 메모리의 라우트 목록을 프레임워크에 이어 주는 RouteConfig·RouteLoadHealthIndicator는 예외로 둠.
     */
    public static ArchRule infrastructureMustNotUseReaderOrStore(String base) {
        String infrastructure = cs(base) + ".infrastructure.";
        DescribedPredicate<JavaClass> readerOrStore = resideInAPackage(cs(base) + ".application.ports.out..")
                .and(simpleNameEndingWith("Reader").or(simpleNameEndingWith("Store")));
        ArchCondition<JavaClass> condition = new ArchCondition<>("자기가 구현하지 않은 Reader나 Store를 쓰지 않음") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                List<String> places = javaClass.getDirectDependenciesFromSelf().stream()
                        .filter(dependency -> readerOrStore.test(dependency.getTargetClass()))
                        .filter(dependency -> !javaClass.getAllRawInterfaces().contains(dependency.getTargetClass()))
                        .map(Dependency::getDescription)
                        .toList();
                events.add(new SimpleConditionEvent(javaClass, places.isEmpty(), "구현하지 않은 포트를 씀: " + places));
            }
        };
        return classes().that().resideInAPackage(infrastructure + ".")
                .and().doNotHaveFullyQualifiedName(infrastructure + "config.RouteConfig")
                .and().doNotHaveFullyQualifiedName(infrastructure + "adapter.gateway.RouteLoadHealthIndicator")
                .should(condition)
                .because("조회와 저장은 UseCase와 도메인 서비스를 거침 → 검증과 트랜잭션을 건너뛰지 않게 함");
    }

    /** @Transactional은 application.service에만 (클래스와 메서드 모두). */
    public static ArchRule transactionsMustOnlyBeUsedInApplicationService(String base) {
        ArchCondition<JavaClass> condition = new ArchCondition<>("@Transactional이 없음") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                List<String> places = Stream.concat(
                                javaClass.isMetaAnnotatedWith(Transactional.class) ? Stream.of(javaClass.getName()) : Stream.empty(),
                                javaClass.getMethods().stream().filter(method -> method.isMetaAnnotatedWith(Transactional.class))
                                        .map(JavaMethod::getFullName))
                        .toList();
                events.add(new SimpleConditionEvent(javaClass, places.isEmpty(), "@Transactional이 있음: " + places));
            }
        };
        return classes().that().resideInAPackage(base + "..")
                .and().resideOutsideOfPackage(cs(base) + ".application.service..")
                .should(condition)
                .because("트랜잭션은 UseCase 하나를 단위로 엶 (기존 서비스와 같은 위치)");
    }

    /** domain.dto·application.dto → domain.model 금지. 목록의 제네릭 인자(List<엔티티>)로 담은 것도 봄. */
    public static ArchRule dtosMustNotDependOnDomainModel(String base) {
        String c = cs(base);
        return noClasses().that().resideInAnyPackage(c + ".domain.dto..", c + ".application.dto..")
                .should().dependOnClassesThat().resideInAPackage(c + ".domain.model..")
                .because("엔티티를 DTO에 담지 않고 필요한 칸만 옮김 (기존 서비스와 같은 모양)");
    }

    /** 들어오는 어댑터(web, gateway, messaging.in, scheduler) → application.service 직접 의존 금지. */
    public static ArchRule inboundAdaptersMustNotDependOnApplicationService(String base) {
        return noClasses().that().resideInAnyPackage(
                        cs(base) + ".infrastructure.adapter.web..",
                        cs(base) + ".infrastructure.adapter.gateway..",
                        cs(base) + ".infrastructure.adapter.messaging.in..",
                        cs(base) + ".infrastructure.adapter.scheduler..")
                .should().dependOnClassesThat().resideInAPackage(cs(base) + ".application.service..")
                .because("들어오는 어댑터는 application.ports.in(UseCase)으로만 부름");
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
                        c + ".infrastructure.adapter.scheduler..",
                        c + ".infrastructure.adapter.dto..")
                .because("패키지 뼈대는 command 모듈 표준을 따름");
    }

    /**
     * 기준 패키지 아래 클래스는 기준 패키지 바로 아래(진입점), 공통 패키지(exception, web, base, utils),
     * commandservice 아래에만 둠. 그 밖에 둔 클래스가 계층 규칙을 빠져나가지 못하게 함.
     */
    public static ArchRule classesMustResideInRootSharedOrCommandService(String base) {
        return classes().that().resideInAPackage(base + "..")
                .should().resideInAnyPackage(base, ex(base) + "..", web(base) + "..", entityBase(base) + "..",
                        utils(base) + "..", cs(base) + "..")
                .because("계층 규칙은 commandservice 아래에만 걸리므로 그 밖에는 진입점과 "
                        + "starter와 같은 배치의 공통 클래스(exception, web, base, utils)만 둠");
    }

    /** 공통 패키지(exception, web, base, utils) → commandservice 의존 금지. */
    public static ArchRule sharedPackagesMustNotDependOnCommandService(String base) {
        return noClasses().that().resideInAnyPackage(ex(base) + "..", web(base) + "..", entityBase(base) + "..", utils(base) + "..")
                .should().dependOnClassesThat().resideInAPackage(cs(base) + "..")
                .because("공통 클래스는 모든 계층이 쓰므로 계층 쪽에 의존하지 않음 (starter와 같은 방향)");
    }

    /** 예외(Throwable 하위) 클래스는 exception 패키지에만 둠. */
    public static ArchRule throwablesMustResideInExceptionPackage(String base) {
        return classes().that().resideInAPackage(base + "..")
                .and().areAssignableTo(Throwable.class)
                .should().resideInAPackage(ex(base) + "..")
                .because("팀에서 domain.model은 DB 표·엔티티에 대응하므로 예외는 starter처럼 exception에 둠");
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

    /** record를 쓰지 않음 (안쪽 클래스 포함). 값 묶음은 lombok을 붙인 일반 클래스로 둠. */
    public static ArchRule recordsMustNotBeUsed(String base) {
        return noClasses().that().resideInAPackage(base + "..")
                .should().beAssignableTo(Record.class)
                .because("기존 서비스는 record를 쓰지 않음");
    }

    /**
     * 필드 주입 금지. ArchUnit GeneralCodingRules의 주입 애노테이션 조건을 기준 패키지 필드에만 적용함
     * (조건이 보는 애노테이션: Spring @Autowired·@Value, javax·jakarta @Inject·@Resource, Guice @Inject).
     * 설정 값(@Value)은 기존 서비스처럼 필드로 받으므로 뺌.
     */
    public static ArchRule noFieldInjection(String base) {
        return noFields().that().areDeclaredInClassesThat().resideInAPackage(base + "..")
                .and().areNotAnnotatedWith(Value.class)
                .should(GeneralCodingRules.BE_ANNOTATED_WITH_AN_INJECTION_ANNOTATION)
                .because("다른 빈은 생성자 주입만 씀 (@RequiredArgsConstructor + private final)");
    }

    /** 설정 값(@Value)은 필드로만 받음: 생성자와 메서드의 인자에 붙이지 않음. */
    public static ArchRule valuesMustBeInjectedIntoFields(String base) {
        ArchCondition<JavaClass> condition = new ArchCondition<>("생성자와 메서드의 인자에 @Value가 없음") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                javaClass.getCodeUnits().forEach(codeUnit -> {
                    boolean annotated = codeUnit.isAnnotatedWith(Value.class)
                            || codeUnit.getParameters().stream().anyMatch(parameter -> parameter.isAnnotatedWith(Value.class));
                    if (annotated) {
                        events.add(SimpleConditionEvent.violated(javaClass, codeUnit.getFullName() + " 에 @Value가 있음"));
                    }
                });
            }
        };
        return classes().that().resideInAPackage(base + "..")
                .should(condition)
                .because("설정 값은 @Value 필드로 받음 (기존 서비스와 같은 모양)");
    }

    /** Environment는 JwtConfig와 DatabaseConfig만 씀 (서명 키 4개, DB 비밀번호). */
    public static ArchRule environmentMustOnlyBeUsedForSecrets(String base) {
        String config = cs(base) + ".infrastructure.config.";
        return noClasses().that().resideInAPackage(base + "..")
                .and().doNotHaveFullyQualifiedName(config + "JwtConfig")
                .and().doNotHaveFullyQualifiedName(config + "DatabaseConfig")
                .should().dependOnClassesThat().areAssignableTo(Environment.class)
                .because("설정 값은 @Value로 받고, 오류 문구에 값이 나오면 안 되는 비밀 5개만 Environment로 읽음 (ADR-018)");
    }

    /** service·adapter(dto 제외) 클래스의 static 아닌 필드는 @Value 말고는 final (요청 처리 중 상태를 두지 않음). */
    public static ArchRule serviceAndAdapterFieldsMustBeFinal(String base) {
        String c = cs(base);
        return fields().that().areDeclaredInClassesThat(
                        resideInAnyPackage(
                                c + ".application.service..",
                                c + ".domain.service..",
                                c + ".infrastructure.adapter..")
                                .and(not(resideInAPackage(c + ".infrastructure.adapter.dto.."))))
                .and().areNotStatic()
                .and().areNotAnnotatedWith(Value.class)
                .should().beFinal()
                .because("주입받은 의존만 필드로 두고 바꾸지 않음 (인스턴스 여러 대·동시 요청에서 상태를 두지 않음)");
    }

    /** 패키지별 이름 접미사 (adapter.gateway·config·domain.code·domain.model은 정하지 않음). */
    private static Map<String, String> nameSuffixes(String base) {
        String c = cs(base);
        Map<String, String> suffixes = new LinkedHashMap<>();
        suffixes.put(c + ".application.ports.in", "UseCase");
        suffixes.put(c + ".application.ports.out", "Reader|Store|Client|Producer");
        suffixes.put(c + ".application.service", "Service");
        suffixes.put(c + ".application.dto",
                "UseCaseInput|UseCaseOutput|ProducerDto|Response|QueryReaderInput|QueryReaderOutput");
        suffixes.put(c + ".domain.service", "DomainService");
        suffixes.put(c + ".domain.dto", "DomainServiceInput|DomainServiceOutput");
        suffixes.put(c + ".infrastructure.adapter.dto", "Request|Response|ConsumerDto");
        suffixes.put(c + ".infrastructure.adapter.web", "Controller");
        suffixes.put(c + ".infrastructure.adapter.database", "ReaderImpl|StoreImpl|Repository");
        suffixes.put(c + ".infrastructure.adapter.proxy", "ClientImpl");
        suffixes.put(c + ".infrastructure.adapter.messaging.out", "ProducerImpl");
        suffixes.put(c + ".infrastructure.adapter.messaging.in", "Consumer");
        suffixes.put(c + ".infrastructure.adapter.scheduler", "SchedulerImpl");
        return suffixes;
    }

    /** 이름 규칙 (최상위 클래스만): 패키지마다 정한 접미사로 끝남. */
    public static ArchRule classNamesMustMatchPackageSuffix(String base) {
        Map<String, String> suffixes = nameSuffixes(base);
        String[] packages = suffixes.keySet().stream().map(p -> p + "..").toArray(String[]::new);
        ArchCondition<JavaClass> condition = new ArchCondition<>("패키지별 이름 접미사로 끝남") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                String pkg = javaClass.getPackageName();
                String suffix = suffixes.entrySet().stream()
                        .filter(e -> pkg.equals(e.getKey()) || pkg.startsWith(e.getKey() + "."))
                        .map(Map.Entry::getValue)
                        .findFirst()
                        .orElseThrow();
                String regex = ".+(" + suffix + ")";
                boolean ok = Pattern.matches(regex, javaClass.getSimpleName());
                events.add(new SimpleConditionEvent(javaClass, ok,
                        javaClass.getName() + " 이름이 " + suffix + " 중 하나로 끝나지 않음"));
            }
        };
        return classes().that().resideInAnyPackage(packages)
                .and().areTopLevelClasses()
                .should(condition)
                .because("이름으로 계층과 역할을 알 수 있게 함 (참고 모듈 command 표준)");
    }

    /** application.ports 아래 최상위 타입은 인터페이스. */
    public static ArchRule portsMustBeInterfaces(String base) {
        return classes().that().resideInAPackage(cs(base) + ".application.ports..")
                .and().areTopLevelClasses()
                .should().beInterfaces()
                .because("포트는 어댑터가 구현할 약속이므로 인터페이스로 둠");
    }

    /**
     * exception의 ErrorInfo enum 모양 (starter ErrorInfo와 같게, 의존 없이 직접 정의).
     * 상수 이름 ERROR_숫자4자리, 생성자 (String code, String message, HttpStatus httpStatus),
     * getCode·getMessage·getHttpStatus, public static ErrorInfo valueOfCode(String).
     */
    public static ArchRule errorInfoMustHaveStarterShape(String base) {
        ArchCondition<JavaClass> condition = new ArchCondition<>("starter ErrorInfo와 같은 모양") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                String name = javaClass.getName();
                if (!javaClass.isEnum()) {
                    events.add(SimpleConditionEvent.violated(javaClass, name + " 가 enum이 아님"));
                    return;
                }
                for (JavaEnumConstant constant : javaClass.getEnumConstants()) {
                    if (!constant.name().matches("ERROR_\\d{4}")) {
                        events.add(SimpleConditionEvent.violated(javaClass,
                                name + " 상수 이름 " + constant.name() + " 가 ERROR_숫자4자리가 아님"));
                    }
                }
                if (javaClass.getConstructors().stream().noneMatch(ArchitectureRules::isErrorInfoConstructor)) {
                    events.add(SimpleConditionEvent.violated(javaClass,
                            name + " 에 (String, String, HttpStatus) 생성자가 없음"));
                }
                requireGetter(javaClass, events, "getCode", String.class);
                requireGetter(javaClass, events, "getMessage", String.class);
                requireGetter(javaClass, events, "getHttpStatus", HttpStatus.class);
                boolean hasLookup = javaClass.getMethods().stream().anyMatch(m -> m.getName().equals("valueOfCode")
                        && m.getModifiers().containsAll(List.of(JavaModifier.PUBLIC, JavaModifier.STATIC))
                        && m.getRawParameterTypes().size() == 1
                        && m.getRawParameterTypes().get(0).isEquivalentTo(String.class)
                        && m.getRawReturnType().equals(javaClass));
                if (!hasLookup) {
                    events.add(SimpleConditionEvent.violated(javaClass,
                            name + " 에 public static ErrorInfo valueOfCode(String) 이 없음"));
                }
            }
        };
        return classes().that().resideInAPackage(ex(base) + "..")
                .and().haveSimpleName("ErrorInfo")
                .should(condition)
                .because("오류 코드 enum은 starter ErrorInfo와 같은 이름·모양으로 둠 (starter 의존은 없음)");
    }

    /**
     * exception의 DomainException 모양 (starter DomainException과 같게, 의존 없이 직접 정의).
     * RuntimeException 직접 상속, 생성자는 정확히 ()·(Throwable)·(ErrorInfo)·(ErrorInfo, String) 4개,
     * static 아닌 필드는 errorInfo(ErrorInfo) 하나.
     */
    public static ArchRule domainExceptionMustHaveStarterShape(String base) {
        String errorInfoName = ex(base) + ".ErrorInfo";
        List<List<String>> expectedConstructors = List.of(
                List.of(),
                List.of(Throwable.class.getName()),
                List.of(errorInfoName),
                List.of(errorInfoName, String.class.getName()));
        ArchCondition<JavaClass> condition = new ArchCondition<>("starter DomainException과 같은 모양") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                String name = javaClass.getName();
                boolean directRuntime = javaClass.getRawSuperclass()
                        .filter(superclass -> superclass.isEquivalentTo(RuntimeException.class))
                        .isPresent();
                if (!directRuntime) {
                    events.add(SimpleConditionEvent.violated(javaClass,
                            name + " 가 RuntimeException을 직접 상속하지 않음"));
                }
                Set<List<String>> actualConstructors = javaClass.getConstructors().stream()
                        .map(constructor -> constructor.getRawParameterTypes().stream()
                                .map(JavaClass::getName)
                                .toList())
                        .collect(Collectors.toSet());
                if (!actualConstructors.equals(Set.copyOf(expectedConstructors))) {
                    events.add(SimpleConditionEvent.violated(javaClass,
                            name + " 생성자가 ()·(Throwable)·(ErrorInfo)·(ErrorInfo, String) 4개가 아님: "
                                    + actualConstructors));
                }
                List<JavaField> instanceFields = javaClass.getFields().stream()
                        .filter(field -> !field.getModifiers().contains(JavaModifier.STATIC))
                        .toList();
                boolean onlyErrorInfo = instanceFields.size() == 1
                        && instanceFields.get(0).getName().equals("errorInfo")
                        && instanceFields.get(0).getRawType().getName().equals(errorInfoName);
                if (!onlyErrorInfo) {
                    events.add(SimpleConditionEvent.violated(javaClass,
                            name + " static 아닌 필드가 errorInfo(ErrorInfo) 하나가 아님: "
                                    + instanceFields.stream().map(JavaField::getName).toList()));
                }
            }
        };
        return classes().that().resideInAPackage(ex(base) + "..")
                .and().haveSimpleName("DomainException")
                .should(condition)
                .because("업무 예외는 starter DomainException과 같은 이름·모양으로 둠 (starter 의존은 없음)");
    }

    /**
     * enum 생성자는 바이트코드에 이름·순서 인자(String, int)가 앞에 붙을 수 있어
     * 뒤의 세 인자가 (String, String, HttpStatus)인지로 봄.
     */
    private static boolean isErrorInfoConstructor(JavaConstructor constructor) {
        List<JavaClass> params = constructor.getRawParameterTypes();
        int n = params.size();
        if (n != 3 && n != 5) {
            return false;
        }
        return params.get(n - 3).isEquivalentTo(String.class)
                && params.get(n - 2).isEquivalentTo(String.class)
                && params.get(n - 1).isEquivalentTo(HttpStatus.class);
    }

    private static void requireGetter(JavaClass javaClass, ConditionEvents events, String methodName, Class<?> type) {
        boolean found = javaClass.getMethods().stream().anyMatch((JavaMethod m) -> m.getName().equals(methodName)
                && m.getRawParameterTypes().isEmpty()
                && m.getRawReturnType().isEquivalentTo(type));
        if (!found) {
            events.add(SimpleConditionEvent.violated(javaClass,
                    javaClass.getName() + " 에 " + type.getSimpleName() + " " + methodName + "() 가 없음"));
        }
    }

    /**
     * adapter.dto와 application.dto의 *Request, *Response 클래스는 @JsonNaming(SnakeCaseStrategy).
     * 그 안에 둔 중첩 클래스(목록의 Row 등)에도 따로 붙임: 바깥 클래스의 @JsonNaming은 중첩 클래스에 적용되지 않음. enum은 칸이 없어 제외함.
     */
    public static ArchRule requestResponseMustUseSnakeCase(String base) {
        String c = cs(base);
        DescribedPredicate<JavaClass> requestOrResponse = new DescribedPredicate<>("*Request, *Response와 그 안의 중첩 클래스") {
            @Override
            public boolean test(JavaClass javaClass) {
                JavaClass outermost = javaClass;
                while (outermost.getEnclosingClass().isPresent()) {
                    outermost = outermost.getEnclosingClass().get();
                }
                String name = outermost.getSimpleName();
                return !javaClass.isEnum() && (name.endsWith("Request") || name.endsWith("Response"));
            }
        };
        ArchCondition<JavaClass> condition = new ArchCondition<>("@JsonNaming(SnakeCaseStrategy)가 붙음") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                boolean ok = javaClass.tryGetAnnotationOfType(JsonNaming.class.getName())
                        .flatMap(annotation -> annotation.get("value"))
                        .filter(value -> value instanceof JavaClass javaValue
                                && javaValue.isEquivalentTo(PropertyNamingStrategies.SnakeCaseStrategy.class))
                        .isPresent();
                events.add(new SimpleConditionEvent(javaClass, ok,
                        javaClass.getName() + " 에 @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)가 없음"));
            }
        };
        return classes().that().resideInAnyPackage(c + ".infrastructure.adapter.dto..", c + ".application.dto..")
                .and(requestOrResponse)
                .should(condition)
                .because("성공 본문 칸은 snake_case (기존 MSA 약속)");
    }

    /** ErrorDto에는 @JsonNaming을 붙이지 않음 (오류 칸은 camelCase). */
    public static ArchRule errorDtoMustNotUseJsonNaming(String base) {
        return noClasses().that().resideInAPackage(ex(base) + "..")
                .and().haveSimpleName("ErrorDto")
                .should().beAnnotatedWith(JsonNaming.class)
                .because("오류 칸 errorCode·errorMessage·extraMessage는 camelCase (기존 MSA 약속)");
    }

    /** System.out·System.err·java.util.logging 금지 (로그는 SLF4J로만, 형식은 logback-spring.xml). */
    public static ArchRule noStandardStreamsOrJavaUtilLogging(String base) {
        return noClasses().that().resideInAPackage(base + "..")
                .should(GeneralCodingRules.ACCESS_STANDARD_STREAMS)
                .orShould(GeneralCodingRules.USE_JAVA_UTIL_LOGGING)
                .because("로그 한 줄 형식을 지키려고 SLF4J(@Slf4j)만 씀");
    }

    /** domain.model의 최상위 클래스(엔티티)는 base.BaseEntity를 상속함. */
    public static ArchRule entitiesMustExtendBaseEntity(String base) {
        return classes().that().resideInAPackage(cs(base) + ".domain.model..")
                .and().areTopLevelClasses()
                .should().beAssignableTo(entityBase(base) + ".BaseEntity")
                .because("등록/수정 기록 칸은 BaseEntity에 한 번만 둠 (기존 서비스의 엔티티와 같은 모양)");
    }

    /** DB 표에 대응하는 클래스(@Table)는 domain.model에만 둠. 다른 곳에 둔 엔티티가 상속 규칙을 빠져나가지 못하게 함. */
    public static ArchRule tablesMustResideInDomainModel(String base) {
        return classes().that().resideInAPackage(base + "..")
                .and().areAnnotatedWith(Table.class)
                .should().resideInAPackage(cs(base) + ".domain.model..")
                .because("엔티티는 domain.model에만 둠");
    }

    /** ports.out의 Store에서 save는 엔티티 하나만 받음. */
    public static ArchRule storeSaveMustTakeOnlyEntity(String base) {
        String c = cs(base);
        ArchCondition<JavaMethod> condition = new ArchCondition<>("인자가 domain.model의 클래스 1개임") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                List<JavaClass> params = method.getRawParameterTypes();
                boolean ok = params.size() == 1
                        && resideInAPackage(c + ".domain.model..").test(params.get(0));
                events.add(new SimpleConditionEvent(method, ok, method.getFullName() + " 의 인자가 엔티티 1개가 아님"));
            }
        };
        return methods().that().areDeclaredInClassesThat().resideInAPackage(c + ".application.ports.out..")
                .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("Store")
                .and().haveName("save")
                .should(condition)
                .because("Store는 save(entity)로 저장함 (기존 서비스와 같은 모양). 로그인 아이디 등은 인자로 받지 않음");
    }

    /** adapter.database의 StoreImpl은 저장만 함: 값을 채우거나 검사하는 보조 메서드(_set, _check, _valid로 시작)를 두지 않음. */
    public static ArchRule databaseStoreImplMustOnlySave(String base) {
        return noMethods().that().areDeclaredInClassesThat().resideInAPackage(cs(base) + ".infrastructure.adapter.database..")
                .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("StoreImpl")
                .should().haveNameMatching("_(set|check|valid).*")
                .because("값 설정과 검사는 도메인 서비스가 하고 StoreImpl은 저장만 함 (기존 서비스와 같은 역할)");
    }

    /**
     * adapter.database의 StoreImpl은 엔티티의 값을 바꾸지 않음: domain.model이나 BaseEntity의 set으로 시작하는 메서드를 쓰지 않음.
     * 보조 메서드의 이름과 관계없이 save나 람다 안에서 부르는 것과 메서드 참조(api::setName)도 봄.
     */
    public static ArchRule databaseStoreImplMustNotCallEntitySetters(String base) {
        DescribedPredicate<JavaAccess<?>> entitySetter = new DescribedPredicate<>("엔티티의 set 메서드") {
            @Override
            public boolean test(JavaAccess<?> access) {
                return resideInAnyPackage(cs(base) + ".domain.model..", entityBase(base) + "..").test(access.getTargetOwner())
                        && access.getTarget() instanceof AccessTarget.CodeUnitAccessTarget
                        && access.getName().startsWith("set");
            }
        };
        return noClasses().that().resideInAPackage(cs(base) + ".infrastructure.adapter.database..")
                .and().haveSimpleNameEndingWith("StoreImpl")
                .should().accessTargetWhere(entitySetter)
                .because("값 설정은 도메인 서비스가 하고 StoreImpl은 저장만 함 (기존 서비스와 같은 역할)");
    }

    /** StoreImpl은 업무 검사를 하지 않음: DomainException을 쓰지 않음 (DB, 메모리 목록 모두). */
    public static ArchRule storeImplMustNotUseDomainException(String base) {
        return noClasses().that().resideInAPackage(cs(base) + ".infrastructure.adapter..")
                .and().haveSimpleNameEndingWith("StoreImpl")
                .should().dependOnClassesThat().haveFullyQualifiedName(ex(base) + ".DomainException")
                .because("검사는 도메인 서비스가 하고 StoreImpl은 저장만 함 (기존 서비스와 같은 역할)");
    }

    /**
     * adapter.database의 StoreImpl에는 포트(application.ports.out 인터페이스)에 있는 메서드만 둠: 이름과 인자가 모두 같아야 함.
     * 보조 메서드를 어떤 이름으로 두어도 잡음. 컴파일러가 만든 메서드(람다, bridge)는 보지 않음.
     */
    public static ArchRule databaseStoreImplMustOnlyHavePortMethods(String base) {
        String c = cs(base);
        DescribedPredicate<JavaMethod> writtenInSource = new DescribedPredicate<>("소스에 직접 쓴 메서드") {
            @Override
            public boolean test(JavaMethod method) {
                return !method.getModifiers().contains(JavaModifier.SYNTHETIC)
                        && !method.getModifiers().contains(JavaModifier.BRIDGE);
            }
        };
        ArchCondition<JavaMethod> condition = new ArchCondition<>("구현하는 포트에 같은 이름과 인자로 있음") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                boolean ok = method.getOwner().getAllRawInterfaces().stream()
                        .filter(resideInAPackage(c + ".application.ports.out.."))
                        .flatMap(port -> port.getMethods().stream())
                        .anyMatch(portMethod -> portMethod.getName().equals(method.getName())
                                && portMethod.getRawParameterTypes().equals(method.getRawParameterTypes()));
                events.add(new SimpleConditionEvent(method, ok, method.getFullName() + " 가 포트에 없음"));
            }
        };
        return methods().that().areDeclaredInClassesThat().resideInAPackage(c + ".infrastructure.adapter.database..")
                .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("StoreImpl")
                .and(writtenInSource)
                .should(condition)
                .because("값을 만들거나 검사하는 보조 메서드는 도메인 서비스에 둠 (참고 모듈 bond_market_making_order, risk_management와 같은 모양)");
    }

    /**
     * 모양 규칙이 패키지로 대상을 찾는 클래스는 정한 패키지에만 둠.
     * 같은 이름을 다른 패키지에 두면 모양 규칙이 보지 못함.
     */
    public static ArchRule wellKnownClassesMustResideInTheirPackage(String base) {
        Map<String, String> packages = Map.of(
                "ErrorInfo", ex(base),
                "DomainException", ex(base),
                "ErrorDto", ex(base),
                "ApiResponse", web(base),
                "BaseEntity", entityBase(base),
                "Code", cs(base) + ".domain.code");
        DescribedPredicate<JavaClass> wellKnown = new DescribedPredicate<>("이름이 " + new TreeSet<>(packages.keySet()) + " 중 하나") {
            @Override
            public boolean test(JavaClass javaClass) {
                return packages.containsKey(javaClass.getSimpleName());
            }
        };
        ArchCondition<JavaClass> condition = new ArchCondition<>("정한 패키지에 있음") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                String expected = packages.get(javaClass.getSimpleName());
                events.add(new SimpleConditionEvent(javaClass, javaClass.getPackageName().equals(expected),
                        javaClass.getName() + " 가 " + expected + " 에 있지 않음"));
            }
        };
        return classes().that().resideInAPackage(base + "..")
                .and(wellKnown)
                .should(condition)
                .because("공통 클래스는 한 곳에만 두고 모양 규칙이 늘 보게 함");
    }

    /**
     * domain.code에는 상수 클래스만 둠: public static final 필드만 있고 메서드가 없음.
     * enum도 두지 않음 (기존 서비스의 Code와 같은 모양).
     */
    public static ArchRule codeClassesMustOnlyHoldConstants(String base) {
        String code = cs(base) + ".domain.code";
        ArchCondition<JavaClass> condition = new ArchCondition<>("public static final 상수만 있음") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                String name = javaClass.getName();
                if (javaClass.isEnum()) {
                    events.add(SimpleConditionEvent.violated(javaClass, name + " 는 enum임"));
                    return;
                }
                List<String> fields = javaClass.getFields().stream()
                        .filter(field -> !field.getModifiers().containsAll(
                                List.of(JavaModifier.PUBLIC, JavaModifier.STATIC, JavaModifier.FINAL)))
                        .map(JavaField::getName)
                        .toList();
                if (!fields.isEmpty()) {
                    events.add(SimpleConditionEvent.violated(javaClass, name + " 에 public static final이 아닌 필드가 있음: " + fields));
                }
                List<String> methods = javaClass.getMethods().stream().map(JavaMethod::getName).toList();
                if (!methods.isEmpty()) {
                    events.add(SimpleConditionEvent.violated(javaClass, name + " 에 메서드가 있음: " + methods));
                }
            }
        };
        return classes().that().resideInAPackage(code + "..")
                .should(condition)
                .because("코드 값은 기존 서비스의 Code처럼 상수로만 둠");
    }

    /** application.service의 최상위 클래스는 application.ports.in의 UseCase를 구현함. */
    public static ArchRule applicationServicesMustImplementInboundPort(String base) {
        String c = cs(base);
        return classes().that().resideInAPackage(c + ".application.service..")
                .and().areTopLevelClasses()
                .should().implement(resideInAPackage(c + ".application.ports.in.."))
                .because("들어오는 어댑터는 UseCase로만 서비스를 부름");
    }

    /** application.service의 최상위 클래스는 @Service. */
    public static ArchRule applicationServicesMustBeAnnotatedWithService(String base) {
        return classes().that().resideInAPackage(cs(base) + ".application.service..")
                .and().areTopLevelClasses()
                .should().beAnnotatedWith(Service.class)
                .because("UseCase 구현체는 @Service로 등록함 (팀 규칙)");
    }

    /** domain.service의 최상위 클래스는 @Component (@Service를 쓰지 않음). */
    public static ArchRule domainServicesMustBeAnnotatedWithComponent(String base) {
        return classes().that().resideInAPackage(cs(base) + ".domain.service..")
                .and().areTopLevelClasses()
                .should().beAnnotatedWith(Component.class)
                .because("도메인 서비스는 @Component로 등록함 (팀 규칙)");
    }

    /** 웹 어댑터에서 요청을 받는 메서드(@GetMapping, @PostMapping 등)는 Mono를 돌려줌. */
    public static ArchRule webHandlersMustReturnMono(String base) {
        return methods().that().areDeclaredInClassesThat().resideInAPackage(cs(base) + ".infrastructure.adapter.web..")
                .and().areMetaAnnotatedWith(RequestMapping.class)
                .should().haveRawReturnType(Mono.class)
                .because("결과를 기다리느라 이벤트 루프를 붙잡지 않게 함");
    }

    /** JWT 라이브러리(jjwt, nimbus-jose-jwt)는 domain.service와 infrastructure.config에서만 씀. */
    public static ArchRule jwtLibrariesMustOnlyBeUsedInDomainServiceAndConfig(String base) {
        String c = cs(base);
        return noClasses().that().resideInAPackage(base + "..")
                .and().resideOutsideOfPackages(c + ".domain.service..", c + ".infrastructure.config..")
                .should().dependOnClassesThat().resideInAnyPackage("io.jsonwebtoken..", "com.nimbusds..")
                .because("토큰 검증과 발급을 한 곳에 모아 검증을 건너뛰는 코드가 생기지 않게 함");
    }

    /** @Qualifier를 쓰지 않음: 같은 종류의 빈이 여럿이면 필드 이름을 빈 이름과 같게 둠. */
    public static ArchRule qualifierMustNotBeUsed(String base) {
        return noClasses().that().resideInAPackage(base + "..")
                .should().dependOnClassesThat().areAssignableTo(Qualifier.class)
                .because("@RequiredArgsConstructor의 생성자는 필드 이름으로 빈을 고름 (기존 서비스와 같은 모양)");
    }

    /** 기동한 뒤 할 일은 ApplicationReadyEvent로 받음: ApplicationRunner, CommandLineRunner를 구현하지 않음. */
    public static ArchRule runnersMustNotBeUsed(String base) {
        return noClasses().that().resideInAPackage(base + "..")
                .should().beAssignableTo(ApplicationRunner.class)
                .orShould().beAssignableTo(CommandLineRunner.class)
                .because("기존 서비스는 @EventListener(ApplicationReadyEvent.class)로 받음");
    }

    /** private 메서드 이름은 _로 시작함. */
    public static ArchRule privateMethodsMustStartWithUnderscore(String base) {
        return methods().that().areDeclaredInClassesThat().resideInAPackage(base + "..")
                .and().arePrivate()
                .and().doNotHaveModifier(JavaModifier.SYNTHETIC)
                .should().haveNameStartingWith("_")
                .because("기존 서비스의 이름 규칙");
    }

    /** BeanUtils를 직접 쓰지 않음: 값 복사는 utils의 MapperUtil로만 함. */
    public static ArchRule beanUtilsMustOnlyBeUsedInMapperUtil(String base) {
        return noClasses().that().resideInAPackage(base + "..")
                .and().doNotHaveFullyQualifiedName(base + ".utils.MapperUtil")
                .should().dependOnClassesThat().areAssignableTo(BeanUtils.class)
                .because("기존 서비스는 MapperUtil.copyProperties를 씀");
    }
}
