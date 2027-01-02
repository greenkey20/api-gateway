# trace_id와 접근 로그

## 1. 정의 (Definition)

- `trace_id`: 요청 하나에 붙이는 번호. 여러 서비스의 로그에서 같은 요청을 이어서 찾는 데 씀
- 접근 로그: 요청마다 누가, 무엇을 불렀고 어떻게 끝났는지 남기는 한 줄

## 2. 왜 생겼나 (Why It Exists)

- 서비스가 여러 개면 요청 하나의 로그가 여러 곳에 흩어짐 → 시각과 사용자로 짐작해 찾아야 함
- 입구에서 번호를 한 번 붙이고 모든 서비스가 같은 번호를 로그에 남기면 한 번에 찾을 수 있음

## 3. 작동 원리 (How It Works)

- 게이트웨이가 UUID를 만들어 하위 요청 헤더, 응답 헤더, 로그에 같은 값을 넣음
- MVC에서는 요청 하나를 스레드 하나가 처리하므로 MDC(스레드에 묶인 저장소)에 한 번 넣으면 끝까지 유지됨
- WebFlux에서는 요청 하나를 여러 스레드가 나눠 처리함 → MDC에 넣어 두면 값이 사라지거나 다른 요청의 로그에 섞임
  - 값은 요청 속성과 Reactor Context(처리 흐름에 묶인 저장소)에 둠
  - 로그를 남기는 순간에만 MDC에 넣고 바로 뺌

## 4. 이 프로젝트 적용 (Tradegene Application)

- 하위 서비스의 `WebInterceptor`는 `trace_id` 헤더가 있으면 그대로 씀 → 기존 서비스를 고치지 않고 이어짐
- 밖에서 온 `trace_id`는 항상 지움. 그대로 쓰면 다른 요청의 번호를 흉내 내 로그를 섞을 수 있음
- 접근 로그의 칸과 예외 = `guide/architecture.md` 3-4절, 결정 = ADR-006, ADR-022

## 5. 관련 코드 (Code Reference)

- `TraceIdFilter.filter()`: UUID 생성, 헤더 덮어쓰기, 요청 속성과 Reactor Context에 저장
- `AccessLogFilter`: 끝난 방식(정상, 오류, 끊김)을 나눠 1줄을 남김
- `GatewayErrorWebExceptionHandler.handle()`: 오류 코드와 사유를 요청 속성에 적음
- `CommonClientImpl.login()`: `Mono.deferContextual`로 `trace_id`를 꺼내 common 호출에 넣음
- `logback-spring.xml`: `access-log`를 INFO로 고정
- 테스트: `TraceIdTest`, `AccessLogTest`

## 6. 대안과 비교 (Alternatives and Trade-offs)

| 방법 | 장점 | 단점 |
|---|---|---|
| 로그를 남기는 순간에만 MDC에 넣음 (선택) | 새 라이브러리 없음, 값이 섞일 틈이 없음 | 프레임워크가 직접 남기는 로그의 칸은 비어 있음 |
| Reactor 자동 전파 (`context-propagation`) | 모든 로그에 자동으로 들어감 | 라이브러리가 늘고, 스레드가 바뀔 때마다 값을 옮기는 비용이 듦 |
| Micrometer Tracing (W3C `traceparent`) | 표준 형식, 구간별 시간까지 보임 | 기존 서비스는 `trace_id` 헤더를 읽음 → 번호가 2개가 됨 |

## 7. 실패 시나리오 (Failure Scenarios)

- 필터가 오류 신호를 받자마자 로그를 남기면 상태가 틀림: 오류 응답은 필터 바깥의 전역 예외 처리기가 나중에 만듦 → 응답을 확정하는 시점(`beforeCommit`)에 남김
- 응답을 받던 중 클라이언트가 끊으면 reactor-netty가 취소가 아니라 완료 신호를 줌 → 완료 신호만으로는 구분되지 않아 연결이 닫혔는지를 봄. 확인됨(실행): 구분하지 않으면 5회 중 5회 `complete`로 남음
- 연결이 닫혔는지만 보면 정상 응답도 `cancel`이 됨: 클라이언트는 마지막 바이트를 받자마자 닫을 수 있어, 게이트웨이가 바쁘면 본문 완료 신호나 필터의 완료 신호보다 연결 종료가 먼저 옴 → 소켓에 쓰지 못한 바이트가 남았는지를 함께 봄 (ADR-022). 확인됨(실행): 코어 2개와 부하에서 고치기 전에는 정상 응답 1,200건 중 36건이 `cancel`, 고친 뒤에는 0건
- 로그인 본문을 보내다 끊으면 취소가 아니라 오류 신호가 옴 → 그대로 두면 게이트웨이 고장(500, `9999`)처럼 남음. 확인됨(실행): 수정 전 12회 중 12회. 요청 본문에서 난 오류인지 표시해 `cancel`로 남기고, 처리기는 그 표시를 보고 ERROR 대신 WARN 1줄을 남김
- 서버의 `LOG_LEVEL`이 `ERROR`이면 전용 logger를 INFO로 고정하지 않으면 접근 로그가 한 줄도 나오지 않음
- 쿼리 문자열을 남기면 토큰이나 고객 정보가 로그 저장소에 쌓임 → 경로만 남김

## 8. 면접 설명 (Interview Explanation)

- "게이트웨이가 요청마다 UUID를 만들어 하위 요청 헤더와 응답 헤더, 로그에 같은 값을 넣었습니다. 기존 서비스가 이미 그 헤더를 로그에 쓰고 있어서 서비스 코드를 고치지 않고 로그가 이어집니다. WebFlux는 요청 하나를 여러 스레드가 처리해서 MDC를 계속 채워 둘 수 없으므로, 값은 요청 속성과 Reactor Context에 두고 로그를 남기는 순간에만 MDC에 넣었습니다. 접근 로그는 요청당 한 줄인데, 오류 응답은 필터가 끝난 뒤에 상태가 정해지기 때문에 응답을 확정하는 시점에 남기도록 했습니다."

## 9. 관련 용어 (Related Terms)

- MDC, Reactor Context, `beforeCommit`, W3C Trace Context, Loki
