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
