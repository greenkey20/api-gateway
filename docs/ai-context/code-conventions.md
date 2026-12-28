# Java 작성 관례 (계층별 클래스 모양)

- 목적: 게이트웨이 Java 코드를 기존 서비스와 같은 모양으로 쓰기 위한 기준 (C-8, C-16). 원칙과 승인된 예외 = ADR-018
- 조회: 2026-12-16 소스 읽기. 등급 = VERIFIED-SRC (따로 적은 것 제외)
- 참고 기준 (2026-12-25 사용자 결정, ADR-018)
  - 작성 방식: 하나은행 저장소(`tradegene`)와 산업은행 저장소(`tradegene_kdb`)가 먼저이고, 그다음이 `tradegene_woori`에서 참고 기준에 맞는 줄
  - 아래 표의 근거는 `tradegene_woori`의 `bond_market_making_order`(BM), `risk_management`(RM), `tradegene-starter`(ST)의 줄이고, 개수는 하나은행과 산업은행 저장소를 센 것임. `exture`, `algorithm_*`는 뺌
  - 근거를 더할 때는 `.claude/scripts/check-references.py`로 확인함
- 경로 약어
  - BM = `bond_market_making_order/src/main/java/com/tradegene/bond_market_making_order/commandservice/`
  - RM = `risk_management/src/main/java/com/tradegene/risk_management/commandservice/`
  - ST = `tradegene-starter/src/main/java/com/tradegene/`
- 적용 표기 = patterns.md (적용·부분 적용·미적용·관례 없음)
- 강제
  - [A] = ArchUnit 규칙 (`src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java`)
  - [소스 검사] = 컴파일하면 남지 않아 소스를 읽어 확인 (`SourceRules.java`, `SourceRuleTest.java`)
  - [R] = reviewer 확인

## 0. 구현 전 절차

1. 만들 클래스와 같은 계층에서 참고 기준에 맞는 기존 클래스를 1개 이상 고름 ("따라 쓸 기존 클래스", 파일:줄)
2. 그 파일을 열어 애노테이션·칸·생성자·이름·주석 모양을 이 문서 표와 대조
3. WebFlux 때문에 안 되는 것만 다르게 씀. 다른 이유로 다르게 써야 하면 구현 전에 사용자 승인을 받음 (승인된 예외 = ADR-018 4-3절)
4. 구현 보고에 참조한 파일:줄을 적음

## 1. 사용자 결정 (C-8, C-16)

| 항목 | 결정 |
|---|---|
| 서비스 빈 애노테이션 | application service(UseCase 구현체) = `@Service`, domain service = `@Component` (팀 규칙, 사용자 설명). 참고 모듈 BM domain service의 `@Service`는 작성자 실수 |
| 오류 enum·예외 이름 | starter와 같은 이름 `ErrorInfo`·`DomainException` (게이트웨이 전용 클래스, starter 의존 없음) |
| record | 쓰지 않음 |
| HTTP 상태 칸 | `org.springframework.http.HttpStatus` |
| 설정 값 | `@Value` 필드로 받음. 그 밖의 필드 주입(`@Autowired`)은 금지. 비밀 5개는 `Environment`로 읽음 (ADR-018 4-3절) |
| import 배치 | 기존 서비스와 같게 (3.10) |
| 테스트 이름 | 한글 메서드 이름 + 한글 `@DisplayName` (팀 공통 관례 없음, 3.11) |

## 2. 빌드

- lombok: `configurations { compileOnly { extendsFrom annotationProcessor } }` + `compileOnly 'org.projectlombok:lombok'` + `annotationProcessor 'org.projectlombok:lombok'`
  - 버전은 적지 않음 (Spring Boot 관리, 3.5.16 = 1.18.46)
  - 근거: BM `build.gradle` 16~20·61~63, RM `build.gradle` 16~20·63~65
  - 테스트용 lombok 선언은 BM과 RM에 없음 → 넣지 않음
- `lombok.config`·`.editorconfig`·checkstyle 없음 (저장소 전체)

## 3. 계층별 관례

### 3.1 `infrastructure/adapter/web` (Controller)

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| `@RestController` `@RequiredArgsConstructor` `@RequestMapping("/api/<자원>")`, 로그를 쓰면 `@Slf4j` | BM `…/web/BondMarketMakingOrderController.java` 20~23, RM `…/web/FimsController.java` 17~19 | 적용 (애노테이션 순서는 모듈마다 달라 강제 안 함) |
| 필드 = `private final XxxUseCase` | BM Controller 25, RM Fims 22 | 적용 [A] |
| 반환 `ResponseEntity<ApiResponse<XxxResponse>>`, `new ResponseEntity<>(ApiResponse.success(response), HttpStatus.OK)` | BM Controller 28·45, RM Fims 25·38 | 부분 적용: `Mono<ResponseEntity<ApiResponse<…>>>` |
| 요청: POST `@RequestBody XxxRequest`, GET `@QueryString XxxRequest`(starter) 또는 `@PathVariable` | BM Controller 28·217·231 | 적용 (`ApiController`). `@QueryString`은 starter의 리졸버가 MVC용이라 같은 이름의 애너테이션과 WebFlux용 리졸버를 만들어 씀 (`web/QueryStringArgumentResolver`) |
| 메서드 이름 = 경로 동사 (`register`·`modify`·`cancel`·`detail`) | BM Controller 28·169·185·217 | 적용 |
| 변환 = private `_set…UseCaseInput(request)`·`_set…Response(output)`, 본문 구역 주석 `/* ===== UseCase 호출 ===== */` | BM Controller 29~45·245~269, RM Fims 27~38 | 적용 |
| 입력은 `useCaseInput`, 응답은 `response` 변수에 담은 뒤 넘김. 호출 안에 `_set…()`을 바로 넣지 않음 | common `EntityController.java` 42~50. UseCase에 넘기는 입력: 변수 하나은행 234곳, 산업은행 354곳, 바로 넣은 곳 둘 다 0. `ApiResponse.success(…)`에 넘기는 응답: 변수 268곳, 424곳, 바로 넣은 곳 둘 다 0 | 적용: `ApiController`. 응답은 `map` 안에서 조립함 (WebFlux). 앞서 만든 `UserController`는 아직 바로 넣음 |
| 입력과 출력 변환 `MapperUtil.copyProperties` (starter). 이름이 다르거나 새로 만드는 칸은 복사한 뒤 setter로 채움 | BM Controller 459. 쓰는 파일: 컨트롤러 하나은행 95/110, 산업은행 129/141. application 95/148, 145/176. domain 119/140, 166/215 | 적용 [A] [소스 검사]: 게이트웨이 `utils/MapperUtil`. 복사 오류를 넘기는 것은 대체값 금지의 예외 (ADR-018 4-3절). 옮기는 곳마다 모든 칸이 채워지는지 `DtoCopyTest`로 확인 |
| 컨트롤러가 UseCase를 2개 이상 둠 | 하나은행 컨트롤러 4개, 산업은행 10개 | 적용: `ApiController`가 저장(`ApiUseCase`)이 커밋된 뒤 라우트 적재(`RouteUseCase.reload`)를 부름. `@Transactional` 메서드 안은 아직 커밋 전이라 application service에서 부르지 않음 |
| 컨트롤러 안 `Thread.sleep`·`throw new RuntimeException(e)` | BM Controller 108·158 | 미적용 (이벤트 루프 블로킹) |

### 3.2 DTO (`application/dto`·`domain/dto`·`infrastructure/adapter/dto`)

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| lombok `@Data` 클래스만. 칸은 `private` 래퍼 타입 | BM `application/dto/BondMarketMakingOrderRegisterUseCaseInput.java` 8, RM `domain/dto/FimsRegisterDomainServiceOutput.java` 7 | 적용 [R] |
| record·`@Builder`·정적 팩토리·직접 작성 getter 0건 | 두 모듈 dto 패키지 검색 | 적용 [A: record] [R: 나머지]. 정적 메서드의 예외 = `ApiResponse.success/error` (ST `web/ApiResponse.java` 23~29) |
| 웹 요청·응답, 하위 호출 응답 = `@Data` + `@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)` | BM `adapter/dto/BondMarketMakingOrderRegisterRequest.java` 9~10, RM `adapter/dto/FimsSendAllResponse.java` 9~10 | 적용 [A]. `ErrorDto`는 `exception` 패키지 (camelCase, PAT-002, ADR-019) |
| 목록 = 중첩 `public static class Row` (각자 `@Data`·`@JsonNaming`), 칸 `List<Row> grid` | BM `adapter/dto/BondMarketMakingOrderRegisterMultiRequest.java` 44~54 | 적용 |
| scroll DTO = starter `ScrollRequestDto`·`ScrollPagingResponseDto` 상속 | RM `application/dto/FimsScrollUseCaseInput.java` 7 | 적용: `base`에 같은 이름의 클래스를 두고 상속함. 상속하는 DTO 하나은행 472개, 산업은행 692개 |
| Kafka 발행 DTO = `@Data`만 (하나은행 77/89, 산업은행 96/105). 나머지는 `@Data @NoArgsConstructor @AllArgsConstructor` | BM `application/dto/BondMarketMakingOrderRegisterAckProducerDto.java` 9~11 | `RouteReloadProducerDto`는 `@Data`만 붙임 |
| 이름: adapter.dto `…Request`·`…Response`·`…ConsumerDto` / application.dto `…UseCaseInput/Output`·`…ProducerDto`·하위 호출 응답 `…Response`·`…QueryReaderInput/Output` / domain.dto `…DomainServiceInput/Output` | 위 파일들, RM `adapter/dto/FimsSendAckConsumerDto.java` 8 | 적용 [A]. `…ConsumerDto` 위치는 BM(`application/dto`)·RM(`adapter/dto`)이 다름 → `adapter/dto` |
| 칸 뒤 한글 `//` 주석 | BM RegisterUseCaseInput 27~55 | 적용 (선택) |
| DTO에 엔티티(`domain/model`)를 담지 않음 | `application/dto`는 다른 서비스 40개 모두, `domain/dto`는 38개 중 35개 (12/25 집계). 담는 것은 `fix_engine_interface`, `krx_bond_interface`, `market_indicator_management`의 파일 4개 | 적용 [A]. application service도 엔티티를 쓰지 않음 (쓰는 곳 하나은행 0/98, 산업은행 1/116) [A] |

### 3.3 `application/ports/in·out`

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| in = `interface XxxUseCase`, `XxxActionUseCaseOutput action(XxxActionUseCaseInput)` | BM `ports/in/BondMarketMakingOrderUseCase.java` 6~23 | 부분 적용: 반환 `Mono<…>` [A: 인터페이스·이름] |
| out Reader = `findBy…`·`existsBy…` (없으면 null), Store = `save(entity)` | BM `ports/out/BondMarketMakingOrderReader.java` 8~17, `…Store.java` 5~7 | 부분 적용: `Mono<…>`, 여러 건은 `Flux<…>`, 없으면 빈 Mono (null 금지). `save`는 엔티티 하나만 받음 [A] |
| 번호(PK)로 1건 조회하는 Reader 메서드 이름: `findBy<엔티티>Id` 모양 45개, `findById` 28개 | BM, RM, common 등의 `ports/out` 집계 (12/25) | `findBy<엔티티>Id` (예 `ApiReader.findByApiId`) |
| Store = DB 저장 또는 Redis 저장(`…CacheStore` 10개는 모두 Redis) | common `ports/out/ProductCacheStore.java`, redis.md 2절 | `RouteCacheStore`는 Redis가 아니라 게이트웨이 메모리의 라우트 목록. 목록 전체를 바꾸는 `replace`와 상태를 읽는 `isLoaded`가 있음. 설정 파일의 라우트를 읽는 것은 `RouteReader`, 비교는 도메인 서비스 (ADR-039) |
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
| `XxxService implements XxxUseCase`, `@Override` + `@Transactional`(조회 `readOnly = true`) | BM Service 32·44~46, RM FimsService 20·25~27. `@Transactional`을 쓰는 application service 하나은행 123/148, 산업은행 163/176 | 적용 [A]: `ApiService`. `Mono`를 돌려주는 메서드에서도 오류면 되돌려지고, 부른 쪽이 결과를 받았을 때는 이미 커밋돼 있음 (VERIFIED-RUN, `ApiTransactionTest`). 저장 말고 메모리만 바꾸는 `RouteService`에는 붙이지 않음 |
| 도메인 서비스에 넘기는 입력은 `domainServiceInput` 변수에 담은 뒤 넘김 | common `EntityService.java` 100~101. 변수 하나은행 339곳, 산업은행 547곳, 바로 넣은 곳 0, 7(파일 1개) | 적용: `ApiService`. 앞서 만든 `UserService`, `AuthenticationService`는 아직 바로 넣음 |
| DomainService 본문 구역: 1. 입력값 검증 / 2. 선조회 / 3. 거래정합성 검증 / 4. 컴포넌트 호출 / 5. 출력값 조립 | BM `domain/service/BondMarketMakingOrderDomainService.java` 41~76, RM `domain/service/FimsDomainService.java` 33~59 | 적용 [소스 검사]. application service에도 구역 주석을 둠 (하나은행 121/148, 산업은행 162/176) |
| `_check…Input` = 필수 누락 `throw new DomainException(ErrorInfo.ERROR_0001, "<칸 한글 이름>")` | BM DomainService 432~459 | 적용 (PAT-013) |
| `_valid…` = 업무 정합성 `throw new DomainException(ErrorInfo.ERROR_0002, "<문장>")` | BM DomainService 385~418 | 적용: `ERROR_0002`, 400 (ADR-014) |
| 정합성 검증은 동작마다 한 메서드에 모두 씀. 검증 메서드끼리 부르지 않음 | common `EntityDomainService.java` 336~371. 검증 메서드가 다른 검증 메서드를 부르는 곳 하나은행 4, 산업은행 3 | 적용: `ApiDomainService`의 `_validRegister`, `_validModify`, `_validCancel` |
| 저장할 엔티티는 변수에 담은 뒤 `save`에 넘김 | common `EntityDomainService.java` 119~120. 변수 239곳, 302곳, 바로 넣은 곳 8, 0 | 적용: `ApiDomainService` |
| 도메인 서비스의 출력 변환 이름 = `_set<동작>Output` | common `EntityDomainService.java` 461. `_set…Output` 320개, 488개, `_set…DomainServiceOutput` 11개, 25개 | 적용: `ApiDomainService`. 앞서 만든 `UserDomainService`, `AuthenticationDomainService`, `RouteDomainService`는 `_set…DomainServiceOutput` |
| 도메인 서비스 메서드가 결과 객체를 바로 돌려줌 | BM DomainService 41~76 | 부분 적용: DB를 조회하면 `Mono<…DomainServiceOutput>`을 돌려줌 (`RouteDomainService.load`) |
| Reader와 Store는 도메인 서비스가 부르고 application service는 부르지 않음 | common, BM, RM, `portfolio`, `bond_order`의 application service 35개 중 34개 (12/25 집계). 들어오는 어댑터가 쓰는 곳 하나은행 3/101 | 적용 [A]. 어댑터와 설정 클래스도 쓰지 않음 [A]. 예외 = 구현 클래스가 자기 포트를 쓰는 것, `RouteConfig`, `RouteLoadHealthIndicator` |
| DB 표 잠금 | 하나은행, 산업은행 0개 | 기존과 다름 (승인된 예외): 등록, 수정, 취소가 `ApiStore.lock()`으로 `tagw.apis`를 잠그고 차례로 저장함. 어긋난 행 하나가 라우트 목록 전체의 적재를 막기 때문 |
| 동기 `throw` | 위와 같음 | 부분 적용: reactive 연산자(`Mono.defer` 등) 안에서 불러 오류 신호가 되게 함 [제안]. 조립 시점에 던지면 오류 신호가 아님 |
| 설정 값 = `@Value` 필드 (`private`, final 아님) | BM Service 41~42. 필드로 받는 파일 하나은행 12, 산업은행 7. 생성자나 인자로 받는 파일 0, 2 | 적용 [A] |

### 3.5 `domain/code`·`domain/model`·오류 enum

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| 코드값 = 상수 클래스 `Code`, `public static final String`, 묶음마다 한글 주석. domain/code에 enum 없음 | BM `domain/code/Code.java` 3~130 (`final class`), RM `domain/code/Code.java` 5~30 (`class`) | 적용 [A], `final`. 직접 쓴 생성자를 두지 않음 (`Code.java`가 있는 서비스 19개 중 17개에 없음). 예외 없음: `domain/code`에 enum이 있는 서비스 하나은행 0/27, 산업은행 0/27. 라우트 원천, 토큰 출처, 인증 실패 사유도 `Code` 상수임 (`ROUTE_SOURCE_…`, `TOKEN_SOURCE_…`, `AUTHENTICATION_FAILURE_…`) |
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
| `@Slf4j`만. `LoggerFactory` 직접 선언 0건 | BM Controller 20, BM ReaderImpl 11 | 적용 [R]. 도메인과 application service에는 로그를 쓰지 않아도 붙임 (도메인 하나은행 103/140, 산업은행 178/212. application 115/148, 132/176). `System.out`·`java.util.logging` 금지 [A] |
| 메시지 = 한글 문장 + `{}` 자리표시자 | BM Controller 79 | 적용 |

### 3.10 공통

| 관례 | 근거 | 게이트웨이 |
|---|---|---|
| 접근 제한자: 칸 `private`, 주입 칸 `private final`, private 메서드는 `_`로 시작 (`_set…`·`_check…`·`_valid…`) | 위 파일들. `_`로 시작하는 private 메서드 하나은행 3,518 / 아닌 것 102, 산업은행 5,006 / 76 | 적용 [A] |
| 상수 = 클래스 맨 위 `private static final` (enum은 생성자 뒤 `BY_CODE`) | ST `web/ApiResponse.java` 12~13, ST ErrorInfo 32 | 적용 |
| import: 일반 패키지(com·jakarta·lombok·org·reactor) 한 묶음 → 빈 줄 → `java.*` → 빈 줄 → static. 같은 패키지 여러 개는 와일드카드 | RM `adapter/database/FimsTransactionDeclarationQueryReaderImpl.java` 3~23, ST ErrorInfo 3~11 | 적용: 한 패키지에서 5개 이상이면 와일드카드 [소스 검사], 묶음 순서 [R]. IntelliJ 기본값으로 보임 (INFERRED) |
| 주석: 구역 주석 `/* ===== */`·칸 뒤 `//` 한글이 중심, Javadoc 드묾 (BM 0, RM 일부) | 검색 집계 | 메서드 위의 설명은 `/** */`로(private 메서드도 같음), 필드와 메서드 안의 설명은 `//`로 씀 [소스 검사]. 클래스와 메서드 설명의 Javadoc은 인계 목적의 승인된 예외임 (한글, 날짜·버전 없음, ADR-018 4-3절) |
| 주입 필드마다 빈 줄을 두지 않음 | 모든 필드 사이에 빈 줄을 둔 서비스 하나은행 3/192, 산업은행 5/254 | 적용 [R] |
| 빈 값 검사 = starter `CommonUtil.isNullOrBlank` (5개 서비스에서 277번), ID는 `isNullOrZero` | ST `utils/CommonUtil.java` 15 | 적용: 게이트웨이 `utils/CommonUtil` [R]. 쓰는 메서드만 둠 |
| `instanceof` 안에서 변수를 선언하지 않음, 화살표 `switch`를 쓰지 않음 | 도메인과 application에 `instanceof` 변수 선언 0, 0. 화살표 `switch` 하나은행 0, 산업은행 1 | 적용 [소스 검사]: 확인한 뒤 형 변환, 분기는 `if` |
| 기동할 때 하는 일 = `@EventListener(ApplicationReadyEvent.class)` | `krx_bond_interface`의 `InterfaceTypeReaderImpl` 84 (하나은행과 산업은행 저장소가 같음) | 적용 [A] (`RouteLoadRunner`) |
| `var` 0건, stream은 RM 일부만 | 검색 집계 | `var` 쓰지 않음 [제안], stream 허용 |
| 들여쓰기 공백 4칸 (Java). build.gradle은 BM 탭·RM 공백 4칸 | 검색 | 공백 4칸 |
| 빈 줄 | BM·RM 다름 | 관례 없음 |

### 3.11 테스트

| 모듈 | 형태 |
|---|---|
| BM | 테스트 없음 |
| RM | JUnit 5 + Mockito, 스프링 컨텍스트 없음, 한글 메서드 이름, `@DisplayName` 없음 (`src/test/…/application/service/EvaluationMidPriceServiceTest.java` 25~57) |
| rule (참고) | 영문 메서드 이름 + 한글 `@DisplayName` |
| 게이트웨이 | 한글 메서드 이름 + 한글 `@DisplayName`, `@SpringBootTest(RANDOM_PORT)`. 기존에 공통 관례가 없어 게이트웨이가 정함 (1절 결정) |

- 팀 테스트는 SVN에 올리지 않으므로 공통 관례로 일반화하지 않음

## 4. ArchUnit 강제 범위

- 규칙 목록과 소스 검사 8가지 = ADR-018 4-5절
- 표의 [A] = ArchUnit(`ArchitectureRules`), [소스 검사] = 컴파일하면 남지 않아 소스를 읽어 확인(`SourceRules`)
- 트랜잭션 위치: `@Transactional`은 application service에만 둠 [A] (도메인 서비스에 쓰는 곳 하나은행 1/81, 산업은행 2/141)
- 다음 후보: DTO 정적 메서드 금지
- 테스트로 못 보는 것 → reviewer: lombok 사용(`@Data`·`@Getter`·`@Slf4j`), 직접 getter, import 묶음 순서, 주석 내용
