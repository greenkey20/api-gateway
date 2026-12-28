# ADR-018 게이트웨이 Java 작성 관례 — 기존 패턴을 그대로 따르고, WebFlux 때문에 안 되는 것만 예외

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-16, 2026-12-26 고침 (참고 기준과 예외의 범위) |
| 결정자 | 사용자 |
| 관련 | 이슈 #30 (C-8), #71 (C-16), PAT-030~045, ADR-004, ADR-015, ADR-019 |

## 1. 배경 (Context)

- 게이트웨이 코드가 기존 서비스와 다른 모양으로 쓰이는 일이 되풀이됨 (P2-2의 7개 파일 중 5개, 그 뒤 라우트와 인증 클래스)
- 원인 2가지
  - 근거로 든 기존 코드가 참고 기준에 맞지 않는 코드였음 (생성자를 직접 쓴 도메인 서비스 3개)
  - 게이트웨이만의 예외를 이유 없이 두었음 (`@Value` 필드 금지, 중첩 record 허용, enum 3개)
- 확인됨(소스): 하나은행 4,115개, 산업은행(kdb) 5,799개, woori 5,070개 파일과 게이트웨이 65개 클래스를 비교함 (`exture`, `algorithm_*` 제외). 클래스마다의 결과 = `docs/reviews/C-16-class-comparison.md`

## 2. 결정 요인 (Decision Drivers)

- 인계받는 회사 개발자가 다른 서비스와 같은 모양으로 읽을 수 있어야 함
- 사람이 매번 잡지 않도록 기계로 확인할 수 있는 것은 테스트로 강제
- 예외는 이유와 승인이 적혀 있어야 함

## 3. 대안 (Alternatives)

### A. 기존 패턴을 그대로 따르고 WebFlux 때문에 안 되는 것만 예외 (선택)
- 장점: 다른 서비스와 모양이 같음. 위반이 테스트 실패로 드러남
- 단점: 규칙 코드가 늘어남. 컴파일러가 잡아 주던 것(enum 분기 누락)을 테스트로 대신함

### B. 기존 관례를 기본으로 하되 게이트웨이에 나은 방식은 예외로 둠
- 장점: 필드가 모두 final이고, 빠진 분기를 컴파일러가 잡음
- 단점: 예외가 계속 늘어 인계받는 사람이 두 방식을 익혀야 함

### C. 문서 관례만 두고 강제하지 않음
- 장점: 규칙 비용 없음
- 단점: 같은 실수가 되풀이됨

## 4. 결정 (Decision)

### 4-1. 원칙

- 기존 패턴을 그대로 따름. WebFlux 때문에 안 되는 것만 예외로 둠
- 참고 기준
  - 작성 방식(클래스 모양, 이름, 주석): 하나은행 저장소(`tradegene`)와 산업은행 저장소(`tradegene_kdb`)가 먼저이고, 그다음이 `tradegene_woori`에서 참고 기준에 맞는 줄
  - 지금 동작하는 약속(헤더, 오류 응답, API 규격): `tradegene_woori`. 누가 썼든 그대로 맞춤
- 다른 이유의 예외는 구현 전에 사용자 승인을 받고 4-3절에 이유와 함께 적음
- 관례의 내용 = `docs/ai-context/code-conventions.md` (계층별 표, 근거 파일과 줄, "몇 개 중 몇 개")
- 근거로 드는 줄은 `.claude/scripts/check-references.py`로 확인함

### 4-2. 기존과 같게 맞춘 것

| 항목 | 게이트웨이 | 기존 개수 (하나은행, 산업은행) |
|---|---|---|
| 설정 값 | `@Value` 필드로 받음 | 필드로 받는 파일 12, 7 / 생성자나 인자로 받는 파일 0, 2 |
| 서비스의 주입 | `@RequiredArgsConstructor`. 생성자를 직접 쓰지 않고 `@Qualifier`도 쓰지 않음 | 도메인 서비스 140/140, 212/215 |
| 코드값 | `Code`의 문자열 상수. `domain/code`에 enum을 두지 않음 | enum 0/27, 0/27 |
| record | 쓰지 않음 | 0, 0 |
| 기동할 때 하는 일 | `@EventListener(ApplicationReadyEvent.class)` | `krx_bond_interface`의 `InterfaceTypeReaderImpl` 84행 |
| DTO 복사 | `MapperUtil.copyProperties` | 컨트롤러 95/110, 129/141. application 95/148, 145/176. domain 119/140, 166/215 |
| Store | 저장만 함. 검사와 비교는 도메인 서비스 | 기존 Store는 저장만 함 |
| private 메서드 이름 | `_`로 시작 | 3,518 / 아닌 것 102, 5,006 / 76 |
| `@Slf4j` | 로그를 쓰지 않아도 서비스에 붙임 | 도메인 103/140, 178/212. application 115/148, 132/176 |
| 주입 필드 | 필드마다 빈 줄을 두지 않음 | 모든 필드 사이에 빈 줄을 둔 서비스 3/192, 5/254 (주입 필드가 2개 이상인 것 가운데). 전혀 없음 130, 174. 종류별로 묶어 사이에만 둠 59, 75 |
| 구역 주석 | 서비스에 둠 | application 121/148, 162/176. domain 139/140, 214/215 |
| `instanceof` | 확인한 뒤 형 변환. 괄호 안에서 변수를 선언하지 않음 | 도메인과 application에 0, 0 |
| 화살표 `switch` | 쓰지 않음 | 0, 1 |
| import | 한 패키지에서 5개 이상이면 와일드카드 | 와일드카드 501개 / 하나씩 14개, 703 / 12 |
| 필드와 메서드 안의 설명 | `//` 주석. Javadoc은 클래스와 메서드 설명에만 (4-3절) | Javadoc 드묾 |

- 서비스 빈 = application service `@Service`, domain service `@Component` (팀 규칙, 사용자 설명)
- 오류 enum과 예외 = starter와 같은 이름 `ErrorInfo`, `DomainException`의 게이트웨이 전용 클래스 (starter 의존 없음). 위치와 모양은 ADR-019
- 테스트 이름 = 한글 메서드 + `@DisplayName` (기존에 공통 관례가 없어 게이트웨이가 정함)

### 4-3. 승인된 예외

| 예외 | 이유 |
|---|---|
| `@ToString.Exclude` | 비밀번호와 토큰이 로그에 찍히지 않게 함 |
| `@Slf4j(topic = …)` | 로그 수준이 ERROR여도 접근 로그와 라우트 적재 결과가 남게 함 |
| 클래스 설명 주석 (Javadoc) | 인계받는 사람이 읽음 |
| 메서드 위의 설명을 `/** */`(Javadoc)로 적음 (private 메서드도 같음) | Java의 표준 형식이고, 새로 만든 모듈이라 인계받는 사람이 IDE에서 메서드 설명을 바로 볼 수 있어야 함 |
| 비밀 5개(서명 키 4개, DB 비밀번호)를 `Environment`로 읽음 | 값이 잘못됐을 때 오류 문구에 비밀이 나오지 않게 함. `JwtConfig`와 `DatabaseConfig`에서만 씀 |
| `FailureReasonException` | 거절 사유를 응답에 내보내지 않고 접근 로그에만 남김 |
| `RouteDomainService`가 잘못된 행을 모아 한 번에 알림 | 고칠 행을 한 번에 봄 |
| 컨트롤러 로그 `RestControllerAop`를 두지 않음 | 비밀번호와 토큰이 든 요청과 응답 본문을 기록하지 않음 |
| 등록, 수정, 취소 때 `tagw.apis`를 잠금 (`LOCK TABLE … IN SHARE ROW EXCLUSIVE MODE`) | 서로 맞지 않는 행이 하나라도 있으면 라우트 목록 전체를 새로 바꾸지 못하고, 그 상태로 다시 시작하면 모든 라우트 요청이 503이 됨 (ADR-039). 동시에 온 요청이 그런 행을 함께 저장하지 못하게 함. 조회는 막지 않음. 기존 서비스에는 DB 잠금이 없음 |
| `ApiDomainService`가 다른 도메인 서비스(`RouteDomainService`)의 검사를 쓰고, 저장하기 전에 활성 행 전체와 비교함 | 저장할 때와 적재할 때의 규칙을 한 곳에 둠. 변수 이름만 다른 경로와 섞인 등록 방식은 1건 조회로 찾지 못함 |
| 하나 남은 활성 행은 취소하지 못함 | 활성 행이 0개면 적재가 거절돼 취소한 라우트가 계속 열림 (ADR-039) |
| 라우트 신호를 커밋한 뒤 `RouteUseCase.reloadAll()`에서 보내고, 보내지 못해도 요청은 성공함 | Redis 신호는 커밋할 때까지 숨겨 둘 수 없음. 놓친 신호는 주기가 맞춤 (ADR-013, ADR-040) |
| Redis가 끊긴 동안의 명령을 바로 실패시킴 (`REJECT_COMMANDS`), Redis 제한 시간을 정함 | WebFlux는 기다리는 스레드가 없어 쌓이는 명령에 끝이 없음 |
| 기다리는 적재를 하나로 합침, 적재와 발행의 지표를 남김 | 신호가 몰려도 반영 시간의 상한을 지킴, 실패를 알림 |
| `RouteSchedulerImpl`이 돌 때마다 로그를 남기지 않고 오류를 여기서 끝냄 | 30초마다 같은 줄이 쌓이지 않게 함. 결과와 실패는 `RouteService`가 이미 남김 |
| Redis 오류를 종류의 이름으로만 남기고, 라이브러리(Lettuce, Netty DNS 조회)의 로그를 끄고 연결 실패를 직접 남김 | 예외 문구와 라이브러리 로그에 Redis 주소가 나옴 (ADR-040 4-3절) |
| Redis 설정 오류의 기동 실패 안내를 바꾸는 `RedisFailureAnalyzer`와 `META-INF/spring.factories` | Spring Boot의 기본 안내가 틀린 값(주소일 수 있음)을 로그에 적음 (ADR-040 4-3절) |
| `RouteSchedulerImpl`이 `_call…` 메서드를 두지 않고 UseCase를 바로 부름 | 넘길 값이 없어 호출 한 줄뿐임 |
| Redis 클라이언트 지표를 끔 (`management.metrics.enable.lettuce=false`) | 지표 응답의 태그에 Redis 주소가 나옴 (ADR-040 4-3절) |
| DB 연결 풀에 keepalive를 켜고 접속을 포기하는 시간을 두지 않음 | 응답 없는 DB에 연결이 5개를 넘어 쌓이지 않게 함 (ADR-040 4-4절) |

- 대체값 금지(모듈 `CLAUDE.md` 2절)의 예외: `MapperUtil.copyProperties`는 기존 서비스처럼 복사 오류를 로그만 남기고 넘김. 받은 쪽이 필수 값을 검사함
  - `JwtAuthenticationFilter`는 사용자 ID나 로그인 아이디가 비면 `1001`로 거절함
  - `GatewayTokenDomainService`는 둘 중 하나가 비거나 사용자 ID가 0이면 `0001`로 거절함
  - 로그인 응답(`UserController`)은 비었는지 검사하지 않음. 칸이 비면 200에 빈 값이 나감
  - 옮기는 곳마다 모든 칸이 채워지는지 `DtoCopyTest`가 확인함

### 4-4. WebFlux 때문에 다른 것

- `Mono`와 `Flux` 반환, WebClient를 쓰는 `CommonClientImpl`, R2DBC 저장소와 엔티티, `AuditConfig`
- 게이트웨이 필터 5개와 관리 API 인증 필터(`AdminAuthenticationFilter`), 요청에 값을 붙이는 `RequestAttributes` (스레드에 값을 묶어 둘 수 없음)
- 질의 문자열을 받는 `@QueryString`의 리졸버와 이를 등록하는 `WebConfig` (starter의 리졸버는 MVC용)
- 목록 조회 `ApiQueryReaderImpl`: QueryDSL 대신 `Criteria`를 쓰고, QueryDSL이 해 주던 `%`와 `_` 처리를 직접 함
- `RouteCacheStoreImpl`, `RouteService`가 직접 구독하는 것 (ADR-039)
- 기존에 없는 기능: 로그인 API와 관리 API 켜고 끄기, `no-store`, 지표의 메서드 묶기, 준비 상태. 하나은행과 산업은행의 소스와 설정에서 찾아 모두 0개임을 확인함

### 4-5. 테스트로 강제하는 것

- ArchUnit 규칙 46개 (`ArchitectureRules`). 규칙마다 위반용 클래스로 실제로 잡는지 확인함 (`ArchitectureRuleSelfTest`)
  - 위치와 의존: 엔티티는 `domain.model`에서 `BaseEntity`를 상속함, DTO는 엔티티를 담지 않음, application service는 Reader와 Store, 엔티티를 쓰지 않음, 어댑터와 설정 클래스도 Reader와 Store를 쓰지 않음 (예외: 구현 클래스가 자기 포트를 쓰는 것, `RouteConfig`, `RouteLoadHealthIndicator`), `@Transactional`은 application service에만 둠, 공통 클래스는 정한 패키지에만 둠, JWT 라이브러리는 `domain.service`와 `infrastructure.config`에서만 씀
  - 모양: record 금지, `domain.code`는 상수만, private 메서드는 `_`로 시작, 이름 접미사, 포트는 인터페이스, `ErrorInfo`와 `DomainException`의 모양, 요청과 응답 DTO는 snake_case, 서비스 빈 애너테이션, 웹 어댑터의 반환은 `Mono`
  - 주입: `@Value`는 필드에만 붙임, 그 밖의 필드 주입 금지, 서비스와 어댑터의 필드는 `@Value` 말고는 final, `Environment`는 비밀을 읽는 설정 클래스 2개에서만, `@Qualifier` 금지
  - Store: `save`는 엔티티 하나만 받음, DB용 `StoreImpl`에는 포트에 있는 메서드만 두고 엔티티의 `set…`를 부르지 않음, 모든 `StoreImpl`은 `DomainException`을 쓰지 않음
  - 그 밖: `ApplicationRunner`와 `CommandLineRunner` 금지, `BeanUtils`는 `MapperUtil`에서만, 표준 출력과 `java.util.logging` 금지
- 컴파일하면 남지 않아 소스를 읽어 확인하는 것 8가지 (`SourceRules`, `SourceRuleTest`): 직접 쓴 생성자, 메서드 설명은 Javadoc이고 필드 설명은 `//`인지, `instanceof` 변수 선언, 화살표 `switch`, 와일드카드 import, 구역 주석, 이름이 같은 칸을 하나씩 옮기는 것, 쓰지 않기로 한 말
- reviewer가 확인하는 것: `@Data`와 `@Getter` 사용, import 묶음 순서, 주석 내용
- 절차: 계획에 "따라 쓸 기존 클래스(파일:줄)"를 적고 developer가 그 파일을 열어 따름

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 게이트웨이 클래스 모양이 다른 서비스와 같고, 다른 곳은 이유가 이 문서에 있음
- 관례 위반 상당수가 로컬 테스트에서 실패로 드러남

### 감수할 것 (Negative)
- 토큰 출처와 라우트 원천이 문자열이라 빠진 분기를 컴파일러가 잡지 못함 → 모르는 토큰 출처는 `1001`로 거절하고, 모르는 라우트 원천은 기동하지 않음 (테스트로 확인)
- DTO의 칸 이름이나 형을 바꾸면 `MapperUtil`이 그 칸을 조용히 비움 → `DtoCopyTest`로 확인
- 이름 규칙은 새 보조 클래스가 생길 때마다 규칙 수정 요청이 생길 수 있음 (규칙 변경 = 승인 사항)
- Spring Cloud Gateway 필터의 설정용 중첩 `Config` 클래스(setter 방식)를 쓰게 되면 필드 final 규칙과 부딪힘

### 남은 위험 (Risks)

- `DB_URL`, `DB_USER`, auth 발급자 값 안에 풀리지 않는 `${…}`가 있으면 Spring의 오류 문구에 그 값이 나올 수 있음 (비밀번호와 서명 키는 `Environment`로 읽어 나오지 않음)
- DTO 정적 메서드 금지는 아직 강제하지 않음
- `StoreImpl` 규칙은 리플렉션으로 값을 넣는 것, 중첩이나 익명 클래스와 상위 클래스에 둔 보조 메서드를 잡지 못함
- 소스 검사는 정규식이라 줄을 특이하게 나눠 쓰면 놓칠 수 있음

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| C8-4 | 새 규칙마다 위반 고정 클래스 | `was violated` | 통과 (`ArchitectureRuleSelfTest` 50건: 위반 33·준수 17, 로컬 12/16) |
| C8-4 | P2-2 수정 전 실제 소스 | record·`ErrorInfo` 모양 규칙 실패 | 확인 (record 규칙 `ApiResponse`·`ErrorDto` 2건 위반, `ErrorInfo` 규칙 대상 0건 실패, 로컬 12/16) |
| C8-4 | P2-2 수정 뒤 실제 소스 | 위반 0 | 통과 (`ArchitectureTest` 18건, 로컬 12/16) |
| C8-5 | lombok 추가 뒤 offline 빌드 | 성공 | 통과 (`gradlew.bat --offline build`, 테스트 106건 실패 0, 로컬 12/16) |
| C8-2 | 게이트웨이 컴파일 결과와 starter jar(`tradegene-starter-1.0.0-plain.jar`) 클래스 모양 비교 (`javap -p`, 상수 이름·패키지 제외) | `ErrorInfo`·`ApiResponse`·`ErrorDto` 같음, `DomainException`은 정한 차이만 | 확인 (`ErrorInfo`·`ApiResponse`·`ErrorDto` 칸·생성자·메서드 같음. `DomainException`은 starter의 빈 생성자·`(Throwable)` 생성자가 없고 `extraMessage` 칸·getter가 더 있음, 로컬 12/16) → ADR-019로 `DomainException`도 starter와 같게 고침 (`domainExceptionMustHaveStarterShape` 통과, 로컬 12/16) |
| C-10 | 2차 규칙을 고치기 전 코드에 적용 | 앞의 4개 실패 | 확인됨(실행) (`Api`의 상속 1건, `ApiStore.save`의 인자 1건, `ApiStoreImpl`의 메서드 3건, `Code`의 생성자. WSL 12/25) |
| C-10 | 코드를 고친 뒤 | 위반 0 | 확인됨(실행) (`ArchitectureTest`, WSL 12/25). 새 규칙마다 위반 고정 클래스로 `was violated`도 확인 (`ArchitectureRuleSelfTest`) |
| C-10 | Reader와 Store 규칙, DTO 규칙을 고치기 전 코드에 적용 | 2개 모두 실패 | 확인됨(실행) (`RouteService` 7건, `RouteBuildDomainServiceInput` 3건. WSL 12/25). 코드를 고친 뒤 위반 0 |
| C-16 | 새 규칙을 고치기 전 코드에 적용 | 실패 | 확인됨(실행) (`BeanUtils`와 `Environment`처럼 어긴 곳이 없던 규칙은 위반용 클래스로 확인. WSL 12/26) |
| C-16 | 코드를 고친 뒤 | 위반 0 | 확인됨(실행) (`ArchitectureTest`, `ArchitectureRuleSelfTest`, `SourceRuleTest`. WSL 12/26) |
| C-16 | 인증 조건 6가지를 일부러 뒤집음 (만료 형, 발급 시각 형, 세션의 사용자 ID 0, 모르는 출처, 빈 로그인 아이디, 숫자가 아닌 `userId`) | 테스트 실패 | 확인됨(실행) (`AuthenticationDomainServiceTest`가 모두 잡음. WSL 12/26) |

## 7. 다시 검토할 조건

- 기존 서비스의 관례가 바뀌거나 팀이 포매터·정적 검사 도구를 도입할 때
- 이름 규칙 예외 요청이 잦아질 때 (규칙 범위를 다시 봄)

## 8. 참고 (References)

- 관례 문서: `docs/ai-context/code-conventions.md`, `docs/ai-context/patterns.md` PAT-030~045
- 규칙: `src/test/java/com/tradegene/api_gateway/architecture/`의 `ArchitectureRules.java`, `SourceRules.java`
