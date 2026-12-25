# Java 작성 관례 (계층별 클래스 모양)

- 목적: 게이트웨이 Java 코드를 기존 tradegene_woori 표준 MSA와 같은 모양으로 쓰기 위한 기준 (C-8)
- 조회: 2026-12-16 소스 읽기. 등급 = VERIFIED-SRC (따로 적은 것 제외)
- 기준 모듈 (2026-12-14 사용자 결정): `bond_market_making_order`(BM), `risk_management`(RM), `tradegene-starter`(ST). 두 모듈이 다르면 `common`·`rule`을 참고로 봄. `exture`·`algorithm_*`는 비교만
- 경로 약어
  - BM = `bond_market_making_order/src/main/java/com/tradegene/bond_market_making_order/commandservice/`
  - RM = `risk_management/src/main/java/com/tradegene/risk_management/commandservice/`
  - ST = `tradegene-starter/src/main/java/com/tradegene/`
- 적용 표기 = patterns.md (적용·부분 적용·미적용·관례 없음)
- 강제
  - [A] = ArchUnit 규칙 (`src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java`)
  - [R] = reviewer 확인. lombok 애노테이션은 SOURCE 보존이라 컴파일 뒤 남지 않음 → ArchUnit으로 확인할 수 없음

## 0. 구현 전 절차

1. 만들 클래스와 같은 계층의 기준 모듈 클래스를 1개 이상 고름 ("따라 쓸 기존 클래스", 파일:줄)
2. 그 파일을 열어 애노테이션·칸·생성자·이름·주석 모양을 이 문서 표와 대조
3. 관례와 다르게 써야 하면(WebFlux·R2DBC·starter 미사용 등) 구현 전에 이유를 보고
4. 구현 보고에 참조한 파일:줄을 적음

## 1. 사용자 결정 (2026-12-16, C-8)

| 항목 | 결정 |
|---|---|
| 서비스 빈 애노테이션 | application service(UseCase 구현체) = `@Service`, domain service = `@Component` (팀 규칙, 사용자 설명). 참고 모듈 BM domain service의 `@Service`는 작성자 실수 |
| 오류 enum·예외 이름 | starter와 같은 이름 `ErrorInfo`·`DomainException` (게이트웨이 전용 클래스, starter 의존 없음) |
| record | DTO·model 패키지 금지. 다른 클래스 안의 작은 중첩 값 묶음만 허용 (RM 선례) |
| HTTP 상태 칸 | `org.springframework.http.HttpStatus` |
| 필드 주입 | 금지 (`@Value` 필드 포함). 설정 값은 생성자·`@Bean` 메서드 인자로 받음 |
| import 배치 | 기준 모듈과 같게 (3.10) |
| 테스트 이름 | 한글 메서드 이름 + 한글 `@DisplayName` (팀 공통 관례 없음, 3.11) |

## 2. 빌드

- lombok: `configurations { compileOnly { extendsFrom annotationProcessor } }` + `compileOnly 'org.projectlombok:lombok'` + `annotationProcessor 'org.projectlombok:lombok'`
  - 버전은 적지 않음 (Spring Boot 관리, 3.5.16 = 1.18.46)
  - 근거: BM `build.gradle` 16~20·61~63, RM `build.gradle` 16~20·63~65
  - 테스트용 lombok 선언은 기준 모듈에 없음 → 넣지 않음
- `lombok.config`·`.editorconfig`·checkstyle 없음 (저장소 전체)

## 3. 계층별 관례

### 3.1 `infrastructure/adapter/web` (Controller)

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| `@RestController` `@RequiredArgsConstructor` `@RequestMapping("/api/<자원>")`, 로그를 쓰면 `@Slf4j` | BM `…/web/BondMarketMakingOrderController.java` 20~23, RM `…/web/FimsController.java` 17~19 | 적용 (애노테이션 순서는 모듈마다 달라 강제 안 함) |
| 필드 = `private final XxxUseCase` | BM Controller 25, RM Fims 22 | 적용 [A] |
| 반환 `ResponseEntity<ApiResponse<XxxResponse>>`, `new ResponseEntity<>(ApiResponse.success(response), HttpStatus.OK)` | BM Controller 28·45, RM Fims 25·38 | 부분 적용: `Mono<ResponseEntity<ApiResponse<…>>>` |
| 요청: POST `@RequestBody XxxRequest`, GET `@QueryString XxxRequest`(starter) 또는 `@PathVariable` | BM Controller 28·217·231 | POST는 적용. `@QueryString`은 미적용(starter MVC 리졸버) → WebFlux 대체 방식은 P4-2에서 정함 |
| 메서드 이름 = 경로 동사 (`register`·`modify`·`cancel`·`detail`) | BM Controller 28·169·185·217 | 적용 |
| 변환 = private `_set…UseCaseInput(request)`·`_set…Response(output)`, 본문 구역 주석 `/* ===== UseCase 호출 ===== */` | BM Controller 29~45·245~269, RM Fims 27~38 | 적용 |
| 출력 변환 `MapperUtil.copyProperties` (starter) | BM Controller 459 | 미적용: 예외를 삼키고 덜 채운 객체를 돌려줌(ST `utils/MapperUtil.java` 33~38) → 대체값 금지와 충돌. `_set…`에서 setter로 채움 |
| 컨트롤러 안 `Thread.sleep`·`throw new RuntimeException(e)` | BM Controller 108·158 | 미적용 (이벤트 루프 블로킹) |

### 3.2 DTO (`application/dto`·`domain/dto`·`infrastructure/adapter/dto`)

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| lombok `@Data` 클래스만. 칸은 `private` 래퍼 타입 | BM `application/dto/BondMarketMakingOrderRegisterUseCaseInput.java` 8, RM `domain/dto/FimsRegisterDomainServiceOutput.java` 7 | 적용 [R] |
| record·`@Builder`·정적 팩토리·직접 작성 getter 0건 | 두 모듈 dto 패키지 검색 | 적용 [A: record] [R: 나머지]. 예외 = `ApiResponse.success/error` (ST `web/ApiResponse.java` 23~29) |
| 웹 요청·응답, 하위 호출 응답 = `@Data` + `@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)` | BM `adapter/dto/BondMarketMakingOrderRegisterRequest.java` 9~10, RM `adapter/dto/FimsSendAllResponse.java` 9~10 | 적용 [A]. `ErrorDto`는 `exception` 패키지 (camelCase, PAT-002, ADR-019) |
| 목록 = 중첩 `public static class Row` (각자 `@Data`·`@JsonNaming`), 칸 `List<Row> grid` | BM `adapter/dto/BondMarketMakingOrderRegisterMultiRequest.java` 44~54 | 적용 |
| scroll DTO = starter `ScrollRequestDto`·`ScrollPagingResponseDto` 상속 | RM `application/dto/FimsScrollUseCaseInput.java` 7 | 부분 적용: 상속 없이 같은 칸을 직접 둠 |
| Kafka DTO = `@Data @NoArgsConstructor @AllArgsConstructor` | BM `application/dto/BondMarketMakingOrderRegisterAckProducerDto.java` 9~11 | 해당 없음. Redis 신호 DTO가 생기면 같은 모양 [제안] |
| 이름: adapter.dto `…Request`·`…Response`·`…ConsumerDto` / application.dto `…UseCaseInput/Output`·`…ProducerDto`·하위 호출 응답 `…Response`·`…QueryReaderInput/Output` / domain.dto `…DomainServiceInput/Output` | 위 파일들, RM `adapter/dto/FimsSendAckConsumerDto.java` 8 | 적용 [A]. `…ConsumerDto` 위치는 BM(`application/dto`)·RM(`adapter/dto`)이 다름 → `adapter/dto` |
| 칸 뒤 한글 `//` 주석 | BM RegisterUseCaseInput 27~55 | 적용 (선택) |
| DTO에 엔티티(`domain/model`)를 담지 않음 | `application/dto`는 다른 서비스 40개 모두, `domain/dto`는 38개 중 35개 (12/25 집계). 담는 것은 `fix_engine_interface`, `krx_bond_interface`, `market_indicator_management`의 파일 4개 | 적용 [A] |

### 3.3 `application/ports/in·out`

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| in = `interface XxxUseCase`, `XxxActionUseCaseOutput action(XxxActionUseCaseInput)` | BM `ports/in/BondMarketMakingOrderUseCase.java` 6~23 | 부분 적용: 반환 `Mono<…>` [A: 인터페이스·이름] |
| out Reader = `findBy…`·`existsBy…` (없으면 null), Store = `save(entity)` | BM `ports/out/BondMarketMakingOrderReader.java` 8~17, `…Store.java` 5~7 | 부분 적용: `Mono<…>`, 여러 건은 `Flux<…>`, 없으면 빈 Mono (null 금지). `save`는 엔티티 하나만 받음 [A] |
| 번호(PK)로 1건 조회하는 Reader 메서드 이름: `findBy<엔티티>Id` 모양 45개, `findById` 28개 | BM, RM, common 등의 `ports/out` 집계 (12/25) | `findBy<엔티티>Id` (예 `ApiReader.findByApiId`) |
| Store = DB 저장 또는 Redis 저장(`…CacheStore` 10개는 모두 Redis) | common `ports/out/ProductCacheStore.java`, redis.md 2절 | `RouteCacheStore`는 Redis가 아니라 게이트웨이 메모리의 라우트 목록. 목록 전체를 바꾸는 `replace`, 비교 `compare`, 상태를 읽는 `isLoaded`가 있음 (ADR-039) |
| out Client = `ApiResponse<XxxResponse> detailXxx(…)`, Producer = `void pubXxx(XxxProducerDto)` | BM `ports/out/CommonClient.java` 6~18, `…Producer.java` 5~18 | 이름 적용. `CommonClient.login`은 `Mono<CommonLoginResponse>`를 돌려줌: 로그인 토큰이 본문이 아니라 쿠키로 와서 `ApiResponse`만으로는 부족함. 인자 3개(아이디, 비밀번호, 접속 IP)는 로그인 요청에 필요한 값임 |
| 이탈: RM `ports/out`에 UseCase, `application/service`에 DTO | RM `ports/out/ContractLegTransactionUseCase.java` | 미적용 [A: 이름 규칙] |

- 게이트웨이 이름의 근거
  - 뒤에 붙는 `UseCase`, `Service`, `DomainService`는 기존 서비스와 같음 (예: `BondMarketMakingOrderUseCase`, `BondMarketMakingOrderDomainService`)
  - `Authentication`은 common과 auth의 토큰 확인 필터 `JwtAuthenticationFilter`에 있는 단어. `AuthenticationUseCase`, `AuthenticationService`는 게이트웨이에서 새로 만든 이름

### 3.4 `application/service`·`domain/service`

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| `@RequiredArgsConstructor` + `private final` | BM `application/service/BondMarketMakingOrderService.java` 30·34~39, RM `application/service/FimsService.java` 19·22~23 | 적용 [A: final] [R: lombok] |
| 빈 애노테이션 | 팀 규칙 = application `@Service`·domain `@Component` (사용자 설명). 저장소 집계(api_gateway·exture·branches·desktop 제외): application `@Service` 254 / `@Component` 74, domain `@Component` 205 / `@Service` 111. BM domain 3개 `@Service`는 작성자 실수 | 적용 (1절 결정) |
| `XxxService implements XxxUseCase`, `@Override` + `@Transactional`(조회 `readOnly = true`) | BM Service 32·44~46, RM FimsService 20·25~27 | 부분 적용: 위치 그대로, 방식은 `TransactionalOperator` (PAT-014·ADR-002) |
| DomainService 본문 구역: 1. 입력값 검증 / 2. 선조회 / 3. 거래정합성 검증 / 4. 컴포넌트 호출 / 5. 출력값 조립 | BM `domain/service/BondMarketMakingOrderDomainService.java` 41~76, RM `domain/service/FimsDomainService.java` 33~59 | 적용 |
| `_check…Input` = 필수 누락 `throw new DomainException(ErrorInfo.ERROR_0001, "<칸 한글 이름>")` | BM DomainService 432~459 | 적용 (PAT-013) |
| `_valid…` = 업무 정합성 `throw new DomainException(ErrorInfo.ERROR_0002, "<문장>")` | BM DomainService 385~418 | 부분 적용: 게이트웨이 해당 코드 (예 `ERROR_1007`) |
| 도메인 서비스 메서드가 결과 객체를 바로 돌려줌 | BM DomainService 41~76 | 부분 적용: DB를 조회하면 `Mono<…DomainServiceOutput>`을 돌려줌 (`RouteDomainService.load`) |
| Reader와 Store는 도메인 서비스가 부르고 application service는 부르지 않음 | common, BM, RM, `portfolio`, `bond_order`의 application service 35개 중 34개 (12/25 집계). 예외 1개는 RM `EvaluationMidPriceService` | 적용 [A] |
| 설정 값(`@Value`)을 받는 도메인 서비스는 생성자를 직접 씀 | `data_management`의 `KrxMarketExecutionDomainService` 28~29, `KrxMarketOrderDomainService` 49~50, `market_indicator_management`의 `KrxIndicatorPartitionDomainService` 55~56 | 적용 (`RouteDomainService`) |
| 동기 `throw` | 위와 같음 | 부분 적용: reactive 연산자(`Mono.defer` 등) 안에서 불러 오류 신호가 되게 함 [제안]. 조립 시점에 던지면 오류 신호가 아님 |
| `@Value` 필드 주입 | BM Service 41~42 | 미적용 [A] (1절 결정) |

### 3.5 `domain/code`·`domain/model`·오류 enum

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| 코드값 = 상수 클래스 `Code`, `public static final String`, 묶음마다 한글 주석. domain/code에 enum 없음 | BM `domain/code/Code.java` 3~130 (`final class`), RM `domain/code/Code.java` 5~30 (`class`) | 적용 [A], `final`. 직접 쓴 생성자를 두지 않음 (`Code.java`가 있는 서비스 19개 중 17개에 없음). 예외 3건: `RouteSourceCode` enum (라우트 원천, P4-4), `TokenSourceCode` enum (자격 증명 출처 COMMON·AUTH·BEARER, 분기 누락을 컴파일로 막기 위함, P3-2 승인), `AuthenticationFailureCode` enum (인증 실패 사유, P3-5). `Code` 모양 ArchUnit 규칙은 이 세 enum만 예외로 둠 → 새 enum은 승인이 필요함 |
| 오류 enum = `@Getter public enum ErrorInfo`, 상수 `ERROR_<4자리>("코드", "문구", HttpStatus.X)`, 칸 `code`·`message`·`httpStatus`, 생성자 직접 작성, 생성자 뒤 `BY_CODE` 맵 + `valueOfCode(String)`(공백·미등록 → null) | ST `exception/ErrorInfo.java` 13~45 | 적용 [A: 모양] (1절 결정: 이름 `ErrorInfo`, 위치 = 게이트웨이 `exception` 패키지, ADR-019). 코드 값·문구 = `guide/api.md` 표. 컴파일 결과를 starter jar 클래스와 `javap -p`로 비교해 칸·생성자·메서드 같음 (VERIFIED-RUN, ADR-018 6절) |
| 엔티티 = `@Data @Entity @Table(name = "…") extends BaseEntity`, `@Id @GeneratedValue(IDENTITY) @Column(name = "id") private Long <엔티티>Id` | BM `domain/model/BondAutoMakingSetting.java` 9~17, RM `domain/model/FimsTransactionDeclaration.java` 9~17. 표준 모듈 `domain/model`은 엔티티가 아닌 클래스가 3개뿐 (12/16 검색) → `domain/model` = DB 표 대응 | 부분 적용: R2DBC `@Table`·`@Id`·`@Column`, 게이트웨이의 `BaseEntity` 상속 [A] (PAT-015). `@Entity`와 `@GeneratedValue`는 JPA 애너테이션이라 없음. `@Table`에 스키마 `tagw`를 적음 (ADR-002 U10) |

### 3.6 예외 (starter `exception` → 게이트웨이 `exception`·`web` 패키지, ADR-019)

- 표준 모듈은 자체 예외 패키지를 두지 않고 starter `com.tradegene.exception`·`com.tradegene.web`을 씀 (VERIFIED-SRC 12/16) → 게이트웨이는 같은 배치로 `com.tradegene.api_gateway.exception`·`com.tradegene.api_gateway.web`에 둠. 예외(Throwable 하위)는 `exception`에만, 두 패키지는 `commandservice`에 의존 안 함 (ArchUnit)

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| `@Getter public class DomainException extends RuntimeException`, 칸 `private final ErrorInfo errorInfo`, 생성자 4개 `()`(→ 9999)·`(Throwable)`·`(ErrorInfo)`·`(ErrorInfo, String)`, 예외 문구 = `문구` 또는 `문구 - 추가` | ST `exception/DomainException.java` 5~34 | 적용 (starter와 같은 모양, ArchUnit, ADR-019). `(Throwable)`은 원인 예외 문구가 응답에 나감 (처리하지 못한 예외와 같음, ADR-020) |
| `ErrorDto` = `@Setter @Getter` 클래스, 칸 3개 | ST `exception/ErrorDto.java` 6~13 | 적용 (starter와 같게 애노테이션 2개만, ADR-019). null 칸은 Spring Boot 기본 Jackson이 내보냄 (테스트) |
| 처리기가 setter로 `ErrorDto`를 채움, `extraMessage = ex.getMessage()` | ST `exception/RestErrorHandler.java` 24~30·58~67 | 적용: `DomainException`·프레임워크 거절(`1003`·`1009`) = `ex.getMessage()` (ADR-019). 그 밖 예외(`9999`)도 `ex.getMessage()` (ADR-020) → starter와 같음 |

### 3.7 `infrastructure/adapter/database·proxy·messaging`

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| `@Component @RequiredArgsConstructor class XxxReaderImpl implements XxxReader` + `private final XxxRepository` | BM `adapter/database/BondMarketMakingOrderReaderImpl.java` 11~15, `…StoreImpl.java` 9~13 | 적용 [A: final·이름]. `StoreImpl`은 저장만 함: 값 설정과 검사는 도메인 서비스 [A: 포트에 있는 메서드만 둠, 엔티티의 `set…` 메서드와 `DomainException`을 쓰지 않음] |
| `interface XxxRepository extends JpaRepository<E, Long>` | BM `adapter/database/BondMarketMakingOrderRepository.java` 9 | 부분 적용: `R2dbcRepository` (ADR-002) |
| proxy = `@FeignClient interface XxxClientImpl extends XxxClient` | BM `adapter/proxy/CommonClientImpl.java` 9~10 | 이름만 적용: `@Component class XxxClientImpl implements XxxClient` (WebClient, 타임아웃 필수) |
| messaging out `…ProducerImpl`(`pub…`), in `…Consumer`(`sub…`, UseCase 직접 호출) | BM `adapter/messaging/out/BondMarketMakingOrderProducerImpl.java` 14~26, `…/in/BondMarketMakingOrderConsumer.java` 17~30 | 이름만 적용 (Redis) [제안] |

### 3.8 `infrastructure/config`

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| `@Configuration public class XxxConfig`, `@Bean public <Type> <camelCase 명사>()` | BM `config/KafkaTopicConfig.java` 8~12, common `config/SecurityConfig.java` 24~36 | 적용 (`CorsConfig` 맞음) |
| config 패키지에 필터 클래스도 둠 | common `config/JwtAuthenticationFilter.java` 29 | `*Config` 접미사는 강제 안 함 |

### 3.9 로그

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| `@Slf4j`만. `LoggerFactory` 직접 선언 0건 | BM Controller 20, BM ReaderImpl 11 | 적용 [R], 로그를 남기는 클래스에만 붙임. `System.out`·`java.util.logging` 금지 [A] |
| 메시지 = 한글 문장 + `{}` 자리표시자 | BM Controller 79 | `{}` 적용, 이모지 미적용 |

### 3.10 공통

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| 접근 제한자: 칸 `private`, 주입 칸 `private final`, 보조 메서드 `private _set…`·`_check…`·`_valid…` | 위 파일들 | 적용 |
| 상수 = 클래스 맨 위 `private static final` (enum은 생성자 뒤 `BY_CODE`) | ST `web/ApiResponse.java` 12~13, ST ErrorInfo 32 | 적용 |
| import: 일반 패키지(com·jakarta·lombok·org·reactor) 한 묶음 → 빈 줄 → `java.*` → 빈 줄 → static. 같은 패키지 여러 개는 와일드카드 | RM `adapter/database/FimsTransactionDeclarationQueryReaderImpl.java` 3~23, ST ErrorInfo 3~11 | 묶음 순서만 적용 [R]. 게이트웨이는 와일드카드를 쓰지 않음. IntelliJ 기본값으로 보임 (INFERRED) |
| 주석: 구역 주석 `/* ===== */`·칸 뒤 `//` 한글이 중심, Javadoc 드묾 (BM 0, RM 일부) | 검색 집계 | 클래스 주석은 인계 목적으로 둠 (한글, 날짜·버전 없음) |
| 빈 값 검사 = starter `CommonUtil.isNullOrBlank` (5개 서비스에서 277번) | ST `utils/CommonUtil.java` 15 | 적용: 게이트웨이 `utils/CommonUtil` [R]. 쓰는 메서드만 둠 |
| `var` 0건, stream은 RM 일부만 | 검색 집계 | `var` 쓰지 않음 [제안], stream 허용 |
| 들여쓰기 공백 4칸 (Java). build.gradle은 BM 탭·RM 공백 4칸 | 검색 | 공백 4칸 |
| 빈 줄 | BM·RM 다름 | 관례 없음 |

### 3.11 테스트

| 모듈 | 형태 |
|---|---|
| BM | 테스트 없음 |
| RM | JUnit 5 + Mockito, 스프링 컨텍스트 없음, 한글 메서드 이름, `@DisplayName` 없음 (`src/test/…/application/service/EvaluationMidPriceServiceTest.java` 25~57) |
| rule (참고) | 영문 메서드 이름 + 한글 `@DisplayName` |
| 게이트웨이 | 한글 메서드 이름 + 한글 `@DisplayName`, `@SpringBootTest(RANDOM_PORT)` (1절 결정) |

- 팀 테스트는 SVN에 올리지 않으므로 공통 관례로 일반화하지 않음

## 4. ArchUnit 강제 범위

- 1차 (C-8): DTO·model record 금지, 필드 주입 금지, 서비스·어댑터 필드 final, 이름 접미사, 포트 = 인터페이스, `ErrorInfo` 모양, 요청·응답 DTO `@JsonNaming` (`ErrorDto` 금지), 표준 출력·`java.util.logging` 금지
- 추가 (ADR-019): 공유 패키지(`exception`·`web`) → `commandservice` 의존 금지, 예외(Throwable 하위)는 `exception`에만, `DomainException` 모양 = starter (상위 클래스·생성자 4개·칸 `errorInfo` 하나)
- 2차 (C-10, 목록 = ADR-018 4절): 엔티티는 `BaseEntity` 상속, Store의 `save` 인자, `StoreImpl`은 저장만, `Code` 모양과 생성자, 공통 클래스 위치, 중첩 `Row` snake_case, 서비스의 `ports.in` 구현과 빈 애너테이션, 웹 어댑터 반환 `Mono`, JWT 라이브러리 사용 위치
- 다음 후보: DTO 정적 메서드 금지, 트랜잭션 위치 (P4-2에서 처음 생김)
- ArchUnit으로 못 봄 → reviewer: lombok 사용(`@Data`·`@Getter`·`@Slf4j`·`@RequiredArgsConstructor`), 직접 getter, import 배치, 주석
