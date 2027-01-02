# 구성과 기존 MSA와의 약속

## 1. 구성

- 게이트웨이는 Spring Cloud Gateway Server WebFlux 독립 애플리케이션입니다 (Netty, 공통 라이브러리 starter 미사용).
- 화면·외부 호출과 기존 MSA 사이에 서서 인증·신원 전파·API별 권한·사용량 제한·장애 격리·요청 추적을 한 입구에서 처리합니다. 기존 MSA 소스는 바꾸지 않습니다.
- 하위 서비스는 쿠버네티스 서비스 이름으로 `http://<서비스>:8000`을 HTTP로 부릅니다. 받은 경로를 바꾸는 규칙은 [api.md](api.md) "하위 서비스 호출"에 있습니다.
- 패키지는 기존 command 모듈 표준을 따릅니다 (`com.tradegene.api_gateway.commandservice` 아래 `application`·`domain`·`infrastructure`). 의존 방향과 클래스 작성 모양 일부(이름 접미사, record 금지, 설정 값은 `@Value` 필드 등)는 ArchUnit 테스트로 강제합니다.
- `commandservice` 밖의 `exception`, `web`, `base`(`BaseEntity`), `utils`(`CommonUtil`, `MapperUtil`) 패키지는 새 계층이 아니라 공통 라이브러리 `tradegene-starter`의 같은 이름 패키지에 해당합니다. 게이트웨이는 starter를 쓰지 않아 직접 둡니다 (ADR-019).
- 상수를 두는 곳은 두 군데입니다.
  - 업무 코드값과 판정 사유: `domain/code` (기존 모듈의 `Code.java`와 같은 자리)
  - 요청을 처리하며 필터끼리 주고받는 값의 이름과 `trace_id` 헤더 이름: `web/RequestAttributes` (기존 모듈에 없는 클래스). WebFlux는 처리 도중 스레드가 바뀔 수 있어 값을 요청 객체에 붙여 넘깁니다. `exception`의 전역 예외 처리기도 이 이름을 쓰는데, `exception`은 `commandservice`를 참조하지 않으므로 `domain/code`에 두지 않습니다.

## 2. 요청 흐름

| 순서 | 단계 | 상태 |
|---|---|---|
| 1 | `trace_id` 부여, 접근 로그 시간 재기 시작 | 구현됨 (`TraceIdFilter`, `AccessLogFilter`, 3-4절) |
| 2 | CORS 처리 (사전 요청이면 게이트웨이가 바로 응답, 허용하지 않은 화면 주소면 403) | 구현됨 (ADR-038) |
| 3 | 예약 경로(`/admin`·`/api`·`/metrics`) 전달 차단 | 구현됨 (ADR-024, 전역 필터 중 가장 먼저) |
| 4 | 전체 시간 제한 시작 (130초) | 구현됨 (ADR-034, `RouteDeadlineFilter`). 아래 5~7을 모두 포함해 잼 |
| 5 | JWT 검증 → 신원 헤더 교체 | common, auth, 게이트웨이 토큰과 화면의 웹 세션 쿠키 검증 구현됨 (ADR-028, ADR-030, ADR-033, ADR-035, [authentication.md](authentication.md)). auth 토큰은 로그인 아이디 조회가 없어 아직 401 |
| 6 | API 권한·정책 확인 | 미구현 (P4) |
| 7 | 하위 서비스로 전달, 하위 CORS 헤더 중복 제거 | 구현됨. 라우트는 설정 파일이나 DB에서 가져오고(ADR-039) 지금은 개발 서버 설정 파일의 서비스 라우트를 씀 (ADR-032, 목록 = [configuration.md](configuration.md) 5절, 개발 서버에서 연결을 확인한 범위 = [runbook.md](runbook.md) 3절) |
| 8 | 접근 로그 1줄, 요청 전체 시간 지표 | 구현됨 (3-4절) |

- SDK 로그인(`POST /api/user/login`)과 관리 API(`/api/api/...`)는 라우트가 아니라 게이트웨이의 컨트롤러가 처리합니다 → 3~7을 거치지 않습니다.
- SDK 로그인: 게이트웨이가 common에 로그인을 대신 요청하고, common 토큰을 확인한 뒤 자기 토큰을 발행합니다 ([authentication.md](authentication.md) 5절).
- 관리 API: 기본은 꺼져 있습니다. 인증 필터(`AdminAuthenticationFilter`)가 common Bearer 토큰을 확인하고([authentication.md](authentication.md) 6절), `tagw.apis`에 저장하고, 커밋한 뒤 컨트롤러가 라우트를 다시 적재합니다. 규격은 [api.md](api.md) "관리 API"에 있습니다.
  - 저장은 표를 잠그고 차례로 합니다. 잘못된 행이 하나라도 있으면 목록 전체를 새로 바꾸지 못하므로, 겹쳐 온 요청이 서로 맞지 않는 행을 함께 저장하는 것을 막습니다. 조회는 막지 않습니다.
  - 적재에 실패해도 저장한 것은 되돌리지 않고 503 `1008`로 알립니다.
- 어느 단계에서든 예외가 나면 전역 예외 처리(`ErrorWebExceptionHandler`)가 아래 3-2절 형식으로 응답합니다.

## 3. 기존 MSA와의 약속

### 3-1. 공통 응답 형식 (`ApiResponse`)

- 게이트웨이가 직접 만드는 응답은 기존 MSA와 같은 `{"status":"success"|"error","content":...}` 형식입니다.
- 하위 서비스 응답은 감싸지 않고 그대로 전달합니다.

### 3-2. 오류 응답

- `content` = `{errorCode, errorMessage, extraMessage}` (camelCase). `extraMessage`는 기존 MSA와 같게 오류 문구 또는 `문구 - 추가 정보`이고, 게이트웨이가 처리하지 못한 예외(`9999`)는 예외 원문입니다.
- 오류 응답 클래스는 공통 라이브러리와 같은 자리에 둡니다: `exception` 패키지(`ErrorInfo`·`DomainException`·`ErrorDto`·전역 예외 처리), `web` 패키지(`ApiResponse`).
- 코드 표와 반환 조건 = [api.md](api.md) "게이트웨이 오류 응답".
- 처리 순서

| 예외 | 응답 | 로그 |
|---|---|---|
| 게이트웨이가 거절 (인증·권한·정책 등, 4xx) | 해당 코드·HTTP 상태 | WARN 한 줄 (메서드·경로·코드) |
| 게이트웨이가 던진 5xx 코드 | 해당 코드·HTTP 상태 | ERROR + 스택 |
| 매칭되는 경로 없음 (404) | `1003` | — |
| 예약 경로 요청 (ADR-024) | 404 + `1003` | WARN 한 줄 |
| 게이트웨이의 컨트롤러가 받을 본문이나 질의 파라미터를 읽지 못함 | 400 + `0003`, 필수 질의 파라미터가 없으면 400 + `0001` (기존 MSA와 같은 코드) | WARN 한 줄 |
| 그 밖 4xx (허용되지 않은 메서드·형식 등) | 원래 상태 + `1009` | WARN 한 줄 |
| 하위 서비스 연결 실패 | 503 + `1005`, `extraMessage` = 고정 문구 | ERROR + 스택 |
| 전체 시간 초과 | 504 + `1006`, `extraMessage` = 고정 문구. 응답을 이미 보내기 시작했으면 연결을 끊음 | ERROR + 스택. 응답을 보내기 시작한 뒤면 접근 로그(`end=aborted`)와 Spring, reactor-netty가 직접 남기는 ERROR (`trace_id` 없음) |
| 5xx·그 밖 예외 | 500 + `9999`, `extraMessage` = 예외 원문 (기존 MSA와 같음) | ERROR + 스택 |

- `LOG_LEVEL`이 `ERROR`이면 WARN 줄은 보이지 않습니다 → 4xx 거절은 접근 로그(3-4절, 항상 출력)로 봅니다. ERROR 로그에는 고장만 남깁니다 (ADR-022). 클라이언트가 로그인 본문을 보내다 끊은 것은 고장이 아니므로 WARN 한 줄만 남깁니다. 연결을 강제로 끊은 경우는 예외가 있습니다 ([runbook.md](runbook.md) 5-1절).
- 로그에는 토큰·쿠키·요청 본문을 남기지 않습니다.

### 3-3. 로그 한 줄

- 형식: `시각(KST, 마이크로초) [레벨] [traceId] [스레드] 메시지` — 기존 MSA와 같습니다.
- 표준 출력으로만 씁니다 (Loki가 수집, 파일 로그 없음).
- `[traceId]` 칸은 게이트웨이 코드가 남기는 요청 로그에 채워집니다. Spring과 Netty가 직접 남기는 로그에서는 비어 있습니다.
- 레벨은 환경 변수 `LOG_LEVEL`로 정합니다 (없으면 INFO).
- 쿼리 문자열은 남기지 않습니다. Spring이 오류 로그에 붙이는 `HTTP GET "경로?쿼리"`에서도 `?` 뒤를 지웁니다 (`logback-spring.xml`). `LOG_LEVEL`을 `DEBUG`로 낮추면 라이브러리가 다른 모양으로 전체 주소를 남길 수 있습니다.

### 3-4. trace_id와 접근 로그

- `trace_id`는 게이트웨이가 요청마다 만드는 UUID 1개입니다. 밖에서 온 같은 이름의 헤더는 쓰지 않고 지웁니다.
- 같은 값이 하위 요청 헤더 `trace_id`, 응답 헤더 `trace_id`, 게이트웨이 로그의 `[traceId]` 칸에 들어갑니다. 로그인 때 common을 부르는 요청에도 넣습니다.
- 기존 MSA는 `trace_id` 헤더 값을 자기 로그에 그대로 쓰므로, 값 하나로 여러 서비스의 로그를 찾을 수 있습니다 (찾는 방법 = [runbook.md](runbook.md) 5-1절).
- 접근 로그는 요청 1건이 끝날 때 1줄입니다. `LOG_LEVEL`과 상관없이 나옵니다.

```
2026-12-28 10:00:00.123456 [INFO] [trace_id] [스레드] access method=POST uri=/app/bond-order/api/... route=bond-order status=401 elapsedMs=12 userId=- errorCode=1001 reason=TOKEN_EXPIRED end=complete
```

| 칸 | 뜻 |
|---|---|
| `uri` | 처음 받은 경로. 쿼리 문자열은 토큰이나 고객 정보가 들어올 수 있어 남기지 않음 |
| `route` | 라우트 이름. 라우트를 거치지 않으면 `-` |
| `status` | 응답 상태. 응답을 보내기 전에 끝나면 `-` |
| `elapsedMs` | 요청을 받은 때부터 끝날 때까지의 시간 (밀리초) |
| `userId` | 인증을 통과했거나 로그인에 성공한 사용자. 그 밖은 `-` |
| `errorCode` | 게이트웨이가 만든 오류 코드. 하위 서비스가 준 오류는 `-` |
| `reason` | 인증 실패 사유 ([authentication.md](authentication.md) 4절) |
| `end` | `complete` = 게이트웨이가 응답을 끝까지 씀 (클라이언트가 다 받았다는 뜻은 아님), `cancel` = 클라이언트가 먼저 끊음 (요청 본문을 보내다 끊은 경우 포함), `aborted` = 응답을 보내던 중 오류나 시간 초과로 끊김 |

- 헬스 체크와 지표 수집(`/metrics`)은 성공(2xx)이면 남기지 않고 실패만 남깁니다.
- 경로 인코딩이 깨진 요청(예: `/%zz`)은 필터까지 오지 않아 `trace_id`와 접근 로그가 없습니다.
- 운영체제의 보내기 버퍼에 다 들어가는 응답(로컬에서는 1.5MB까지)이나 로그인 응답은 클라이언트가 받던 중에 끊어도 `complete`로 남을 수 있습니다. 게이트웨이는 이미 다 쓴 뒤라 어디까지 받았는지 알 수 없습니다.
- 접근 로그를 남길 때 같은 값으로 지표 `api-gateway.requests`도 기록합니다 (`route`, `status`, `errorCode`, `end`). 경로, 사용자, `trace_id`는 지표에 넣지 않습니다. 웹소켓은 연결이 열려 있던 시간이라 지표에서 뺍니다.
- 하위 서비스의 응답 시간은 Spring Cloud Gateway가 만드는 지표 `spring.cloud.gateway.requests`로 봅니다 (조회 방법 = [runbook.md](runbook.md) 5-2절).

### 3-5. CORS

- 모든 경로, GET·POST, 모든 헤더, credentials 허용은 기존 MSA와 같습니다.
- 기존 MSA와 다르게, 설정에 적은 화면 주소만 허용합니다 (`gateway.cors.allowed-origins`, ADR-038). 그 밖의 주소는 웹소켓을 포함해 403이고 하위 서비스를 부르지 않습니다. SDK는 `Origin`을 보내지 않아 영향이 없습니다.
- 화면이 `trace_id`를 읽을 수 있게 이 응답 헤더를 노출합니다.
- 게이트웨이 자체 오류 응답에도 CORS 헤더가 붙습니다 → 화면이 오류 내용을 읽을 수 있습니다.
- 하위 서비스도 CORS 헤더를 붙이면 `Access-Control-Allow-Origin`·`Access-Control-Allow-Credentials`는 게이트웨이 값 하나만 남깁니다.

### 3-6. 웹소켓

- 화면의 `/app/websocket/socket` 연결도 같은 필터를 거칩니다. 인증과 화면 주소 확인은 연결을 맺을 때 한 번만 합니다. 거절하면 연결 전에 401 또는 403으로 답합니다.
- 전체 시간 제한(130초)은 연결을 맺을 때까지만 잽니다. 연결된 뒤에는 끊지 않습니다.
- 접근 로그는 연결이 닫힐 때 1줄 남습니다. `status=101`이고 `elapsedMs`는 연결이 열려 있던 시간입니다. 누가 끊었는지는 구분하지 않고 `end=complete`입니다.
- 하위 `websocket` 서비스가 꺼져 있어도 게이트웨이는 먼저 연결을 받아 준 뒤 바로 끊습니다. 이때 접근 로그는 `elapsedMs`가 짧은 것 말고는 정상 연결과 같습니다.

## 4. 핵심 결정 요약

| 결정 | 내용 |
|---|---|
| 실행 방식 | Spring Cloud Gateway Server WebFlux (하위 대기 중 스레드를 붙잡지 않음) |
| 공통 라이브러리 | starter 미사용, 약속(응답·오류·로그·CORS)은 직접 맞춤 |
| 오류 코드 | 범용 오류와 업무 규칙 위반은 starter 값 재사용(`0001`·`0002`·`0003`·`9999`), 게이트웨이 고유 상황은 `1xxx` |
| 프레임워크 4xx | 원래 HTTP 상태 + `1009`. 본문과 질의 파라미터 오류만 `0001`, `0003` |
| 코드 작성 모양 | 기존 서비스와 같고, WebFlux 때문에 안 되는 것과 승인된 예외만 다름 (ADR-018). lombok(`@Data` DTO·`@RequiredArgsConstructor`·`@Slf4j`), 오류 enum·예외는 starter와 같은 이름·모양의 게이트웨이 전용 `ErrorInfo`·`DomainException`. record와 코드값 enum은 쓰지 않고, DTO 복사는 `MapperUtil`로 함. 일부는 ArchUnit과 소스 검사 테스트로 강제 |
| CORS | 전역 웹 필터 + 하위 CORS 헤더 중복 제거. 허용한 화면 주소만 받음 (ADR-016, ADR-038) |
| 접근 로그 | DB 대신 표준 출력 → Loki. 요청 1건 = 1줄, 서버 로그 레벨과 상관없이 항상 출력 |
| 요청 기록·오류 처리 위치 | 요청 기록 = 접근 로그 필터 1개, 오류 응답·오류 로그 = 전역 예외 처리기 1곳 (하위로 넘기는 요청·관리 API·외부 연동 공통). 기존 MSA의 컨트롤러 AOP·`@RestControllerAdvice`는 두지 않음 (게이트웨이 요청은 컨트롤러를 거치지 않음) |
| JWT 서명 키 위치 | 기존 common·auth처럼 환경별 설정 파일에 값 (ADR-029). 발급처별 설정 키 3개(common, auth, 게이트웨이), 키가 없으면 기동 실패 (자세히 = [configuration.md](configuration.md) 2-3절) |
| 연결 범위 | 조회와 주문을 구분하지 않고 서비스 단위로 연결(`/app/<서비스>/**`). 화면의 웹소켓도 포함. 게이트웨이는 하위 요청을 스스로 다시 보내지 않음 (ADR-032). 웹소켓은 3-6절 |
| DB 접근 | R2DBC로 `tagw` 스키마를 읽고 씀. 연결은 처음 쓸 때 맺고 헬스 상태에는 DB를 넣지 않음 (ADR-002, 설정 = [configuration.md](configuration.md) 3-1절). 라우트 적재가 읽고 관리 API가 씀. 트랜잭션은 application service의 `@Transactional`이고, 등록, 수정, 취소는 `tagw.apis`를 잠그고 차례로 함 |
| 라우트 등록 단위 | 라우트를 DB로 옮길 때 서비스 단위로 시작하고, 권한을 나눠야 하는 서비스만 API 단위로 바꿈. 한 서비스에는 한 방식만 둠 (ADR-036, [api.md](api.md) DB 표). 적재할 때와 관리 API로 저장할 때 같은 규칙으로 확인함 |
| 라우트 목록의 원천 | 설정 파일과 DB 중 한 곳만 씀 (`gateway.route.source`). DB 목록은 기동한 뒤 메모리에 올리고 요청 처리 중에는 DB를 읽지 않음. 첫 적재 전에는 503 `1008`과 readiness DOWN, 적재한 뒤의 실패는 이전 목록 유지. 개발 서버는 아직 설정 파일 (ADR-039) |
| 여러 인스턴스의 라우트 목록 맞추기 | 관리 API가 저장하면 Redis 신호로 알리고, 받은 인스턴스는 DB를 다시 읽음. 신호를 놓쳐도 30초마다 다시 읽음. Redis가 멈춰도 전달과 관리 API는 됨 (ADR-040, 설정 = [configuration.md](configuration.md) 3-2절) |
| 하위 요청 시간 제한 | 인증부터 응답 본문 끝까지 전체 130초. 연결 실패 503 `1005`, 시간 초과 504 `1006` (ADR-034) |
| 게이트웨이 토큰 | Python SDK가 로그인하면 게이트웨이가 10시간 토큰을 발행. HS384, 전용 키 (ADR-033) |
| 외부 연동 인증 | Python SDK와 Excel Add-in은 게이트웨이 로그인과 10시간 토큰을 씀. API 키와 mTLS는 쓰지 않음. Excel Add-in은 아직 연결 전 (ADR-037) |
| 화면 사용자 확인 | 게이트웨이가 웹 세션 쿠키(NextAuth, 암호화된 토큰)를 풀어 사용자 번호와 로그인 아이디를 읽음. 화면의 로그인 방식은 바꾸지 않음 (ADR-035). 화면은 아직 연결 전 |
| JWT 검증 라이브러리 | common·auth와 같은 jjwt 0.11.5. 라이브러리 기본 동작에 기대지 않고 발급처별 알고리즘 고정·`exp` 필수·압축 토큰 거절을 직접 강제 (ADR-027) |
| 인증 필터 | 모든 라우트에 걸리는 전역 필터 1개, 예약 경로 필터 바로 뒤. 인증을 건너뛰는 라우트 없음, 실패는 모두 401 `1001` (ADR-028, [authentication.md](authentication.md)) |
