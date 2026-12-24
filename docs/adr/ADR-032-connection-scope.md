# ADR-032 연결 범위 — 조회와 주문을 구분하지 않고 서비스 단위로 연결

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-23 |
| 결정자 | 사용자 |
| 관련 | P3-6, P3-7, P6-4, L-2, ADR-007 (이 ADR로 대체), ADR-024, ADR-033, ADR-034 |

## 1. 배경 (Context)

- ADR-007은 1/8까지 조회 API만 연결하기로 했음
- 이후 Python SDK와 화면(`tradegene-desktop/web`)을 게이트웨이에 연결하기로 함. 둘 다 주문까지 해야 쓸 수 있음
- 게이트웨이가 하는 일(누구인지 확인, 신원 헤더 교체, 전달)은 조회나 주문이나 같음

## 2. 결정 요인 (Decision Drivers)

- 사용 가능성: SDK와 화면이 실제 업무 흐름을 끝까지 처리할 수 있어야 함
- 데이터 안전: 같은 주문이 두 번 전달되지 않아야 함
- 기존 시스템 호환성: 화면이 쓰는 경로를 그대로 써서 서버 주소만 바꾸게 함

## 3. 대안 (Alternatives)

### A. 조회 API만 연결 (ADR-007)

- 장점: 데이터가 바뀌지 않음
- 단점: SDK와 화면이 주문을 할 수 없음

### B. API를 하나씩 골라 연결

- 장점: 연결한 것만 열림
- 단점: 화면이 부르는 API가 많아 빠뜨리면 화면이 깨짐. API 목록을 관리하는 기능(P4)이 먼저 있어야 함

### C. 서비스 단위로 연결 (선택)

- 장점: 화면이 쓰는 경로 `/app/<서비스>/api/...`와 같음. 서비스마다 설정 4줄
- 단점: 역할별 권한(P4-5) 전에는 로그인한 사용자가 연결된 서비스의 API를 모두 부를 수 있음 (지금 구조와 같음)

## 4. 결정 (Decision)

- C 채택. 조회, 등록, 변경을 구분하지 않음
- 경로: `/app/<서비스>/**` → 앞의 두 칸을 떼고 `http://<서비스>:8000`으로 전달. API 목록을 DB로 관리하기 전까지 환경별 설정 파일에 적음

  ```properties
  spring.cloud.gateway.server.webflux.routes[0].id=bond-order
  spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/app/bond-order/**
  spring.cloud.gateway.server.webflux.routes[0].filters[0]=StripPrefix=2
  spring.cloud.gateway.server.webflux.routes[0].uri=http://bond-order:8000
  ```

- 게이트웨이는 하위 서비스로 보내는 요청을 스스로 다시 보내지 않음: HTTP 클라이언트에 `disableRetry(true)`
  - 게이트웨이가 쓰는 reactor-netty 1.2.18은 연결이 끊겼을 때 요청을 한 번 다시 보내는 기능이 기본으로 켜져 있고, POST를 구분하지 않음
  - 다시 보내는 것은 요청 헤더를 보내기 전에 `Connection reset by peer` 오류가 난 경우뿐임. 하위 서비스가 요청을 받은 뒤에 끊기면 설정과 관계없이 다시 보내지 않음 (확인됨(소스): `HttpObserver.onUncaughtException`이 `hasSentHeaders()`를 확인함)
- 이 설정이 막는 것은 게이트웨이의 자동 재전송뿐임
  - SDK나 사용자가 주문을 다시 보내면 새 주문으로 전달됨
  - 주문이 504(시간 초과)이거나 연결이 끊기면 처리 여부를 알 수 없음 → 다시 보내기 전에 주문 상태를 조회해야 함
- 웹소켓도 게이트웨이를 거침. 화면과 SDK처럼 밖에서 들어오는 요청은 종류와 관계없이 한 입구를 지나게 함
  - 경로 `/app/websocket/**` → `http://websocket:8000`. 화면은 `NEXT_PUBLIC_SOCKET_API_SERVER_URI`를 게이트웨이 주소로 바꿈
  - 누구인지는 연결을 맺을 때 한 번 확인함. 연결된 뒤 오가는 메시지는 확인하지 않고 그대로 전달함
- 바꾸지 않는 것: 사용량 제한과 장애 격리는 게이트웨이 경로에만 적용, 부하 테스트는 목 서버만, 기존 주소는 그대로 남김

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- SDK와 화면이 서버 주소만 바꿔 조회와 주문을 할 수 있음
- 기존 주소로 돌리면 원래대로 동작함

### 감수할 것 (Negative)

- 쉬고 있던 연결을 하위 서비스가 닫는 순간에 요청을 보내면, 예전에는 자동 재전송으로 넘어갈 수 있던 실패가 500 `9999`로 나올 수 있음 (GET도 같음) → 개발 서버에서 가끔 나는 `9999`를 봄
- 게이트웨이를 다시 시작하면 열려 있던 웹소켓이 모두 끊김 → 화면이 다시 연결하는지 테스트로 확인
- 게이트웨이 결함이 등록, 변경 요청에도 영향을 줌 → 배포 전 로컬 테스트로 전달 건수와 신원 헤더를 확인

### 남은 위험 (Risks)

- 주문 서비스와 그 뒤 단계(DB 제약, 메시지 처리)가 같은 주문을 걸러내는지 확인하지 않음 → L-2
- SDK가 실패한 요청을 자동으로 다시 보내는지 확인하지 않음 → P6-4

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR32-001 | `/app/<서비스>/api/...` 요청 | 앞의 두 칸을 뗀 경로로 하위 서비스에 전달 | 확인됨(실행) (`ServiceRouteTest`). 개발 서버의 28개 서비스도 확인됨(실행) (2026-12-24, 각 서비스의 `/metrics/health/readiness` 200) |
| ADR32-002 | 토큰 없음 / 등록하지 않은 서비스 | 401 / 404 | 확인됨(실행) (`ServiceRouteTest`) |
| ADR32-003 | 요청 헤더를 보내기 직전에 끊김, `disableRetry` 설정 전과 후 | 설정 뒤에는 시도 1번 | 아래 표 A-1, A-2 |
| ADR32-004 | 하위 서비스가 POST를 받은 뒤 끊김, 설정 전과 후 | 하위 서비스가 받은 요청 1건 | 아래 표 B |
| ADR32-005 | 하위 서비스가 오류를 주거나 늦게 응답 | 하위 서비스가 받은 요청 1건 | 확인됨(실행) (`StaticRouteForwardingTest`, `RouteDeadlineTest`) |
| ADR32-006 | 웹소켓 연결: 정상 세션 쿠키 / 없거나 틀린 쿠키 | 연결되고 메시지가 전달됨 / 연결 전에 401 | 확인됨(실행) (`WebSocketRouteTest`). 개발 서버는 미확인 |
| ADR32-007 | 웹소켓을 오래 열어 둠 / 게이트웨이를 다시 시작함 | 연결이 유지됨 / 화면이 다시 연결됨 | 미확인 (화면을 연결할 때). 시간 제한에 끊기지 않는 것은 확인됨(실행) (`WebSocketRouteTest`) |

재전송 결과 (`HttpClientRetryTest`, Windows. 라우트용과 common용 클라이언트가 같음)

| 상황 | 설정 전: 시도 / 하위 수신 | 설정 뒤: 시도 / 하위 수신 |
|---|---|---|
| A-1. 헤더를 보내기 직전에 연결을 닫음 | 1 / 0 | 1 / 0 |
| A-2. 헤더를 보내기 직전에 `Connection reset by peer` 오류를 코드로 넣음 | **2 / 1** | **1 / 0** |
| B. 본문까지 받은 뒤 끊음 | 1 / 1 | 1 / 1 |

- "설정 전" 값은 설정을 넣기 전 코드에서 한 번 잰 것임. A-1, A-2의 설정 전 동작은 `HttpClientRetryTest`의 대조 테스트(기본 `HttpClient`)로 다시 볼 수 있고, B의 설정 전 값은 다시 재지 않음
- 확인한 효과: A-2에서 두 번째 시도가 없어짐
- 확인하지 못한 것: 설정 전에도 하위 서비스가 같은 요청을 두 번 받은 경우는 재현되지 않음 → 이 설정이 중복 주문을 막았다고 말할 수 없음. A-2는 실제 네트워크 끊김이 아니라 오류를 넣어 만든 상황이고, 리눅스에서는 실행하지 않음
- B의 끊김은 Windows에서 `Connection reset`으로 나타남. 재전송을 일으키는 문구는 `Connection reset by peer`라, 받은 뒤에 이 문구가 오는 경우는 테스트가 아니라 소스로만 확인함

## 7. 다시 검토할 조건

- API 목록과 역할별 권한(P4)을 만들 때 (서비스 단위 → API 단위)
- 고객사 운영에 적용할 때 (L-2)

## 8. 참고 (References)

- 화면이 쓰는 서비스 경로: `tradegene-desktop/web/src/api/common/apps.ts`
- 화면의 웹소켓 연결: `tradegene-desktop/web/src/contexts/websocket/WebsocketClientProvider.tsx`
- 주문 등록: `bond_order`의 `BondOrderDomainService.register`
