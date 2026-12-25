# ADR-039 라우트 목록의 원천 — DB 목록을 메모리에 올려 쓰고, 한 번에 한 원천만 켬

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-25 |
| 결정자 | 사용자 (P4-4 계획 승인) |
| 관련 | P4-4, P4-1, P4-2, P4-6, ADR-002 (U4), ADR-013, ADR-032, ADR-036 |

## 1. 배경 (Context)

- 설정 파일의 라우트를 `tagw.apis`로 옮김 (ADR-032, ADR-036). 옮기는 동안 로그인, 조회, 주문 전달이 끊기지 않아야 함
- 개발 서버의 기존 서비스는 파드가 1개이고 배포할 때 이전 파드를 먼저 끔 (게이트웨이도 같은지는 미확인) → 새 파드가 라우트를 적재하지 못하면 대신 받을 파드가 없음

## 2. 결정 요인 (Decision Drivers)

- 사용 가능성: DB가 멈춰도 이미 뜬 게이트웨이는 계속 전달함
- 보안: DB에서 취소한 라우트가 다른 원천으로 열리지 않음
- 운영 복잡성: 코드를 고치지 않고 되돌림

## 3. 대안 (Alternatives)

### A. 한 번에 한 원천, 메모리에 적재 (선택)

- 장점: 어느 목록이 쓰이는지 분명함. 요청 처리와 기동이 DB를 기다리지 않음
- 단점: 다시 띄울 때 DB가 있어야 라우트 요청을 받음

### B. 설정 파일과 DB를 합침

- 장점: 옮기기 쉬움
- 단점: DB에서 취소해도 설정 파일의 라우트로 전달됨

### C. DB가 안 되면 설정 파일로 대신함

- 장점: 기동할 때 DB가 없어도 됨
- 단점: 취소한 라우트가 되살아남. 대체값 금지 규칙과 어긋남

### D. 라이브러리가 목록을 갱신할 때마다 DB를 읽음

- 장점: 코드가 적음
- 단점: 라이브러리가 기동 스레드에서 목록을 기다려(`WeightCalculatorWebFilter`) DB가 멈추면 기동이 멈추거나 실패함 → ADR-002 U4와 어긋남

## 4. 결정 (Decision)

- A 채택. `gateway.route.source`로 원천을 고름. 다른 값이면 기동 실패

  | 값 | 요청을 처리하는 라우트 | DB |
  |---|---|---|
  | `properties` (기본) | 설정 파일 | 읽지 않음 |
  | `compare` | 설정 파일 | 읽어서 id, 조건, 필터, uri를 비교하고 로그에만 남김. 실패해도 요청에 영향 없음. 옮긴 뒤 지움 |
  | `database` | `tagw.apis`의 활성 행 | 기동한 뒤와 `RouteUseCase.reload()`를 부를 때 읽음 |

- `database`의 첫 적재
  - 끝날 때까지 readiness DOWN, 맞는 라우트가 없는 `/app/**` 요청은 503 `1008`
  - 한 번에 10초까지 기다리고, 실패하면 5초 뒤 다시 함. 횟수 제한이 없고 스스로 종료하지 않음
- 적재한 뒤 다시 적재하다 실패하면 이전 목록을 그대로 씀. readiness도 UP
- 활성 행이 0개이거나 한 행이라도 규칙(`guide/api.md` DB 표)에 어긋나면 목록 전체를 바꾸지 않음. 첫 적재도 같음
- 적재는 한 번에 하나씩 차례로 함 → 먼저 시작한 조회가 늦게 끝나 새 목록을 덮는 일이 없음
- 적재 코드를 나누는 곳
  - `RouteDomainService.load()`: 조회, 검증, 순서 정하기, 목록 교체나 비교
  - `RouteService.reload()`: 적재를 차례로 실행하고 결과를 로그로 남김
- 기존 서비스와 다르게 쓴 점 (2026-12-25 사용자 승인)

  | 기존 서비스 | 게이트웨이 | 이유 |
  |---|---|---|
  | 도메인 서비스에 스레드를 바꾸거나 제한 시간을 거는 코드가 없음 | 조회에 10초 제한을 걸고, 검증과 교체는 `Schedulers.boundedElastic()`에서 함 | 목록 교체는 스레드를 막을 수 있어 이벤트 루프에서 하면 안 됨. 제한 시간을 교체까지 걸면 실패로 기록됐는데 목록은 바뀔 수 있음 |
  | 도메인 서비스의 입력은 `…DomainServiceInput` | 입력 없음 | 넘길 값이 없음. 활성 행을 도메인 서비스가 직접 조회함 |
  | UseCase 메서드는 인자를 받음 | `RouteUseCase.reload()`는 인자와 출력이 없음 | 전체를 다시 읽는 일이라 넘길 값이 없음 |
  | application service는 권한 확인, 도메인 서비스 호출, 출력 조립을 하고 `@Transactional`을 붙임 | `RouteService`는 차례로 실행하는 것과 로그만 있고 `@Transactional`이 없음 | 겹쳐 부르면 이전 목록이 새 목록을 덮을 수 있음. 읽기 1번이라 트랜잭션이 필요 없음 |
  | `@Slf4j`에 이름을 주지 않음 | `@Slf4j(topic = "route-load")` | `LOG_LEVEL`이 ERROR여도 적재 결과가 보여야 함 |

- 이 결정으로 만든 클래스 전체를 기존 서비스와 비교해 더 찾은 점 (2026-12-25 사용자 승인)

  | 기존 서비스 | 게이트웨이 | 이유 |
  |---|---|---|
  | 참고한 모듈(`common`, `bond_market_making_order`, `risk_management`)에서 상태 필드를 둔 application service는 `risk_management`의 2개(`EvaluationService`, `EvaluationMidPriceService`)이고, 직접 `subscribe`해 차례로 실행하는 것은 없음 | `RouteService`가 앞 적재의 끝(`lastReload`)을 기억하고 직접 `subscribe`함 | 적재를 차례로 실행하고, 부른 쪽이 취소해도 끝까지 하기 위함 |
  | 성공 로그를 도메인 서비스가 남김 (`common`의 `ProductCacheDomainService`) | 성공과 실패 로그를 모두 `RouteService`가 남기고, 실패는 예외 종류(`DomainException`, `TimeoutException`, `DataAccessException`)별로 문구를 나눔 | DB 장애와 잘못된 행은 되풀이될 수 있어 한 줄만 남기고, 예상하지 못한 오류만 스택을 남김 |
  | 한 메서드 안에 구역 주석 1~5가 있음 | `RouteDomainService`는 2번이 `load()`에, 3~5번이 `_apply`에 있음. `RouteService`에는 구역 주석이 없음 | 조회와 그 뒤의 처리가 다른 스레드에서 실행됨. `RouteService`에는 나눌 단계가 없음 |
  | 도메인 서비스는 `@RequiredArgsConstructor`로 주입받음 | `RouteDomainService`는 생성자를 직접 씀 (선례는 `data_management` 2개, `market_indicator_management` 1개) | 조회 제한 시간을 `@Value` 생성자 인자로 받음. 필드에 `@Value`를 붙이는 것은 금지돼 있음 |
  | 첫 잘못에서 예외를 던짐 | 잘못된 행을 모두 모아 한 번 던짐 (문구에는 20건까지) | 목록 전체를 거절하므로 고칠 행을 한 번에 보여 줌 |
  | 도메인 서비스에 웹 클래스가 없음 | `RouteDomainService`가 Spring의 `PathPattern`, `HttpMethod`를 씀 | Spring Cloud Gateway와 같은 경로 문법으로 검증하고, 구체적인 경로가 먼저 오게 순서를 정함 |
  | 설정 값에 따른 분기는 서비스 안에서 문자열로 함 (`bond_market_making_order`의 `activeProfiles.contains("prod")`) | `RouteSourceCode` enum을 빈으로 만들어 클래스 4개가 씀 | 설정 값이 틀리면 기동할 때 한곳에서 거절하고, 나머지는 정해진 3가지만 다룸 (ADR-018의 enum 예외) |
  | Store의 인자는 엔티티나 단순 값 | `RouteCacheStore`는 도메인 서비스 출력의 `Row` 목록을 받음 | 저장하는 것이 엔티티가 아니라 검증하고 순서를 정한 라우트임 |
  | 참고한 모듈(`common`, `bond_market_making_order`, `risk_management`)의 Store는 저장만 하고 구현 클래스에 보조 메서드가 없음 | `RouteCacheStore`에 `compare`(다르면 `DomainException`)와 `isLoaded`가 있고, 구현 클래스에 상태 필드 3개, `synchronized`, 보조 메서드 4개가 있음 | 설정 파일의 라우트와 적재 상태를 구현 클래스만 알고, 라우트를 Spring Cloud Gateway의 모양으로 바꿔야 함. `compare`는 옮긴 뒤 지움 |
  | 메모리 목록도 `adapter/database`에 있음 (`krx_bond_interface`의 `InterfaceTypeReaderImpl`) | `adapter/gateway`에 있고 Spring Cloud Gateway의 인터페이스도 구현함 | 목록을 읽는 쪽이 Spring Cloud Gateway임 |
  | 어댑터와 설정 클래스는 자기가 구현하는 `ports.out`만 씀 | `RouteLoadHealthIndicator`와 `RouteConfig`가 `RouteCacheStore.isLoaded()`를 직접 부름 | 메모리의 상태 값 하나를 읽는 일이라 계층마다 메서드를 더하지 않음 |
  | 기동할 때 읽는 것은 `@EventListener(ApplicationReadyEvent.class)` | `RouteLoadRunner`(`ApplicationRunner`)가 성공할 때까지 5초마다 다시 함 | DB가 없어도 기동하고, DB가 돌아오면 재시작 없이 켜져야 함 |
  | 서비스마다 따로 둔 헬스 항목과 맞는 경로가 없을 때의 처리가 없음 | 준비 상태 항목 `routeLoad`와, 404와 503을 나누는 처리기(`RouteConfig`) | 첫 적재 전에는 요청을 받지 않아야 함 |

- 메모리 목록의 이름은 `RouteCacheStore` (2026-12-25 사용자 결정, 선택지: `RouteStore` 그대로 / `RouteCacheStore` (선택))
  - DB 저장소(`ApiStore`)와 구분됨. 기존 서비스의 `…CacheStore` 10개는 모두 Redis지만 이것은 게이트웨이 메모리임
  - Spring Cloud Gateway에 라우트를 넘기는 코드라 구현은 `adapter/gateway`에 둠
- 라우트 id: 서비스 단위는 서비스 이름, API 단위는 `<서비스>.<api_identification>` → 지금의 지표와 로그 이름이 이어짐
- 겹치는 경로는 Spring `PathPattern` 비교로 더 구체적인 것을 먼저 씀. 같으면 경로 글자, 메서드 순
- 라우트의 필터는 앞 두 칸을 떼는 `StripPrefix`뿐이고 DB에 필터 칸을 두지 않음 → 라우트가 인증 뒤에 신원 헤더를 바꿀 수 없음

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 요청 경로에 DB 호출이 없음
- 설정 한 줄로 되돌림
- 켜기 전에 실제 파드에서 접속, 권한, 데이터를 `compare`로 확인할 수 있음

### 감수할 것 (Negative)

- 다시 띄울 때 DB가 필요함
- 옮기는 동안 두 곳에 같은 라우트를 둠
- P4-2와 P4-6이 끝나기 전에는 DB에 직접 넣은 행이 재시작해야 반영됨

### 남은 위험 (Risks)

- 잘못된 행 하나가 다음 기동을 막음. 그동안 readiness가 DOWN이라 관리 API에도 닿지 않아 DB를 직접 고쳐야 함
- 적재 하나가 성공도 실패도 하지 않고 멈추면 뒤의 적재가 모두 기다림 (조회에는 10초 제한이 있고, 검증과 교체에는 없음) → P4-6
- 이전 목록을 얼마나 오래 써도 되는지는 정하지 않음 (ADR-002 U3, P4-6)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR39-001 | 등록한 경로 / 등록하지 않은 경로 / 등록이나 취소 뒤 `reload()` | 전달 / 404 `1003`과 하위 0건 / 재시작 없이 다음 요청부터 반영 | 확인됨(실행) (2026-12-25 WSL, `DatabaseRouteTest`, 실제 PostgreSQL은 `RouteFromDatabaseTest`) |
| ADR39-002 | 기동할 때 DB 오류, 응답 없음, 잘못된 행 | 기동됨, readiness DOWN, `/app/**` 503 `1008`, 로그인은 됨. 고치면 재시작 없이 전달되고 readiness UP | 확인됨(실행) (2026-12-25 WSL, `RouteFirstLoadTest`) |
| ADR39-003 | 적재한 뒤 DB 오류, 잘못된 행, 빈 목록 | 이전 목록으로 계속 전달, readiness UP, ERROR 로그 | 확인됨(실행) (2026-12-25 WSL, `DatabaseRouteTest`) |
| ADR39-004 | 요청을 계속 보내며 100번 다시 적재 / 적재가 겹침 | 모두 200 / 나중에 저장한 값이 남음 | 확인됨(실행) (2026-12-25 WSL, `DatabaseRouteTest`) |
| ADR39-005 | 겹치는 경로의 행을 넣은 순서만 바꿈 | 같은 라우트로 감 | 확인됨(실행) (2026-12-25 WSL, `RouteDomainServiceTest`, `DatabaseRouteTest`) |
| ADR39-006 | `compare`에서 행이 다르거나 DB 오류 | 요청은 설정 파일의 라우트로 전달, 다른 점은 로그 | 확인됨(실행) (2026-12-25 WSL, `RouteCompareTest`) |
| ADR39-007 | 30행으로 만든 라우트와 개발 서버 설정 파일의 라우트 비교 | 같음 | 확인됨(실행) (2026-12-25 WSL, `DevRouteConfigTest`) |
| ADR39-008 | DB가 연결을 유지한 채 멎어 적재가 7번 시간을 넘김 (풀 최대 5개) | DB가 풀리면 다시 적재됨 | 확인됨(실행) (2026-12-25 WSL, `RouteFromDatabaseTest`, 컨테이너를 멈췄다 풂. 운영 제한 시간으로도 한 번 확인함) |
| ADR39-009 | 게이트웨이(Spring Cloud Gateway)가 새 목록으로 바꾸는 데 실패 | 이전 목록으로 되돌리고, 첫 적재 전이면 적재하지 않은 상태 그대로 | 확인됨(실행) (2026-12-25 WSL, `RouteCacheStoreImplTest`) |
| ADR39-010 | 개발 서버에서 `compare`, `database`로 배포 | `guide/runbook.md` 2-2절의 확인을 모두 통과 | 미확인 |

## 7. 다시 검토할 조건

- 잘못된 행 때문에 기동하지 못하는 일이 실제로 생길 때
- 라우트마다 필터나 포트를 다르게 줘야 할 때

## 8. 참고 (References)

- 코드: `RouteService`, `RouteDomainService`, `RouteCacheStoreImpl`, `RouteConfig`, `RouteLoadRunner`
- 옮기는 순서와 되돌리기: `guide/runbook.md` 2-2절
- 라이브러리: Spring Cloud Gateway 4.3.5 `CachingRouteLocator`, `WeightCalculatorWebFilter`, `RouteDefinitionRouteLocator`
