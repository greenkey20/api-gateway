# 인증과 신원 헤더 교체 보안 감사 (2026-12-25, 기준 커밋 24fc2a3)

## 1. 결론

- 토큰을 위조하거나 다른 사용자로 꾸며 들어오는 길은 검토한 범위에서 찾지 못함
- 12/28 SDK 연동 테스트를 막는 문제도 찾지 못함
- 고칠 것 1건(A1): 로그인한 사용자가 자기 신원 헤더를 지우고 요청할 수 있음

| 분류 | ID | 무슨 일이 생길 수 있는지 | 심각도 |
|---|---|---|---|
| 12/28 전에 고칠 것 | A1 | 로그인한 사용자가 `Connection` 헤더에 `user_id`를 적어 보내면 신원 헤더가 빠진 채 하위 서비스로 감. 하위는 사용자 번호를 0으로 읽어, 누가 한 요청인지 기록이 틀림 | Medium |
| 나중에 고쳐도 되는 것 | A2 | 하위 서비스가 꺼지거나 늦으면, 남기지 않기로 한 쿼리 문자열(조회 조건)이 오류 로그에 남음 | Low |
| 나중에 고쳐도 되는 것 | A3 | 로그인한 사용자가 라우트로 common 로그인을 부르며 접속 IP를 꾸미면, 로그인 이력에 거짓 IP가 남음 | Low |
| 나중에 고쳐도 되는 것 | A5 | 로그인 아이디에 한글이 있으면 하위에 `???`로 감. 글자 수가 같은 다른 사람과 구분되지 않음 (`user_id`는 맞음) | Low |
| 고치지 않아도 되는 것 | A4 | `test_token` 쿠키로 온 POST는 화면 주소(Origin)가 없어도 통과함. 브라우저는 다른 페이지가 시킨 POST에 Origin을 붙이므로 앞에서 막힘 | Low |

### 정할 것

- 질문: A1을 12/28 전에 개발 서버까지 배포할지, 코드만 고쳐 두고 다음 SVN 커밋에 함께 올릴지
- 추천: 코드만 고쳐 둠. SDK가 일부러 보내지 않으면 생기지 않고, 테스트 직전에 서버를 바꾸지 않는 편이 안전함

## 2. 감사 범위

- 대상: `src/main` 전체, `src/test`의 인증, 로그인, 웹소켓, 라우트, 로그 테스트, 관련 ADR, `docs/reviews`
- 방법: 메인 세션이 읽은 뒤, reviewer agent가 메인 세션의 결과를 모른 채 따로 검토함. A1~A4는 양쪽이 각각 찾았고 A5는 reviewer가 찾음
- 재현: 실제 쓰는 버전의 라이브러리 jar에 값을 넣어 확인함. 게이트웨이 전체를 띄워 요청을 보낸 것은 아님
- 제외: 키가 든 프로필 설정 파일, 개발 서버, Gradle 실행
- 경로 약어: `G` = `src/main/java/com/tradegene/api_gateway/commandservice`, `T` = `src/test/java/com/tradegene/api_gateway`

## 3. 체크리스트

| 항목 | 코드 위치 | 테스트 | 판정 |
|---|---|---|---|
| S1 서명, 알고리즘, 만료, 클레임, 발급처 판별 | `G/domain/service/AuthenticationDomainService.java:95-337`, `G/infrastructure/config/JwtConfig.java:82-227` | `CommonJwtAuthenticationTest`, `AuthJwtAuthenticationTest`, `GatewayJwtAuthenticationTest`, `SessionCookieAuthenticationTest` | 충족 |
| S2 발급처별 키 설정 분리 | `JwtConfig.java:54-62` | `JwtConfigTest` | 충족 |
| S3 사용자 조회 실패 시 거절 | `JwtAuthenticationFilter.java:152-156` | `AuthJwtAuthenticationTest` | 해당 없음 (조회는 P3-3. 지금은 모두 거절) |
| S4 신원 헤더 교체 | `JwtAuthenticationFilter.java:165-182` | `CommonJwtAuthenticationTest` AUTH-009, AUTH-019 | 미충족 (A1). 보통의 요청에서는 맞음 |
| S5 `trace_id` 덮어쓰기 | `TraceIdFilter.java:27-42` | `TraceIdTest` | 미충족 (A1). 보통의 요청에서는 맞음 |
| S6 API 권한 | 없음 | 없음 | 미충족 (P4-5에서 만듦, 이미 아는 것) |
| S7 제한 시간, 재시도 | `RouteDeadlineFilter.java`, `CommonClientImpl.java:69-86`, `HttpClientConfig.java:22-41` | `RouteDeadlineTest`, `HttpClientRetryTest`, `UserLoginTest` | 충족 |
| S8 기록 금지, 오류 응답 | `AccessLogFilter.java:190-216`, `GatewayErrorWebExceptionHandler.java:67-113` | `AccessLogTest` AUTH-018, `GatewayErrorLogTest`, `UserLoginTest` | JWT, 키, 비밀번호, 본문은 충족. 쿼리 문자열은 미충족 (A2) |
| S9 비밀 값의 위치 | `application.properties:57-59` | 해당 없음 | 충족 (공통 설정만 봄) |
| S10 보안 테스트 목록 | 해당 없음 | 사용자 조회 실패와 조회 시간 초과만 없음 (P3-3) | 일부 충족. 공백은 5절 |

## 4. 발견 사항

### A1. `Connection` 헤더로 신원 헤더를 지울 수 있음 (확인된 결함, Medium)

- 위치: `G/infrastructure/adapter/gateway/JwtAuthenticationFilter.java:165-182`, `TraceIdFilter.java:33-39`
- 원인: Spring Cloud Gateway의 `RemoveHopByHopHeadersFilter`(4.3.5, 늘 켜져 있음)가 `Connection`에 이름이 적힌 헤더를 지움. HTTP 규칙에 맞는 동작이지만, 게이트웨이가 신원 헤더를 넣은 뒤에 실행됨
- 재현 (라이브러리에 직접 넣음)

  | `Connection` 값 | 남은 헤더 |
  |---|---|
  | `keep-alive` | `user_id`, `employee_number`, `trace_id`, `entity_id` 모두 |
  | `user_id, Employee_Number, trace_id` | `entity_id`만 |
  | `Upgrade, user_id, employee_number` (웹소켓 모양) | `trace_id`, `entity_id` |

- 전제: 유효한 토큰이나 세션이 있어야 함. 헤더를 일부러 적어야 하므로 보통의 SDK 요청에서는 생기지 않음
- 영향
  - 하위 `WebInterceptor.java:20-40`은 없는 `user_id`를 0으로, 없는 `trace_id`를 새 값으로 채움 → 하위 기록에서 누가 했는지와 게이트웨이 로그와의 연결이 끊김
  - 다른 사용자로 꾸미지는 못함. 게이트웨이 접근 로그에는 `userId`가 남음
  - 사용자 번호 0인 주문을 하위 서비스가 받는지는 확인하지 않음
- 권고: 하위로 보낼 요청의 `Connection` 값에서 `user_id`, `employee_number`, `trace_id`, `entity_id`, `portfolio_id`를 뺌. 헤더를 통째로 지우면 웹소켓 연결이 깨지므로 `Upgrade`는 남김. 재현 테스트를 먼저 만듦

### A2. 오류 로그에 쿼리 문자열이 남음 (확인된 결함, Low)

- 위치: `src/main/java/com/tradegene/api_gateway/exception/GatewayErrorWebExceptionHandler.java:77, 99, 111` (예외를 스택째 기록), `:56-58` (응답을 보낸 뒤의 오류를 Spring에 넘김)
- 원인
  - Spring이 예외에 `HTTP GET "경로?쿼리"` 문구를 붙임. 재현 출력: `HTTP GET "/app/svc/a?name=query-value"`
  - 응답을 보내던 중의 오류는 Spring `HttpWebHandlerAdapter`가 쿼리가 든 주소와 함께 ERROR로 남김 (바이트코드로만 확인)
- 영향: "쿼리 문자열은 남기지 않음"(`AccessLogFilter.java:40`, `guide/architecture.md:78`)과 다름. `LOG_LEVEL=ERROR`인 서버에서도 남음. 토큰은 헤더와 쿠키로만 받으므로, 보통은 조회 조건이 남음
- 이미 정한 "ERROR 로그의 내부 주소"(P3-6 R1)와는 다른 문제임
- 권고: 처리기에서 그 문구를 뺀 예외를 기록함. 응답을 보내던 중의 로그는 따로 다룸

### A3. 라우트에서 `HTTP_CLIENT_IP`를 꾸밀 수 있음 (확인된 결함, Low)

- 위치: `JwtAuthenticationFilter.java:168-179` (이 헤더를 지우지 않음)
- 재현 조건: 로그인한 사용자가 `POST /app/common/api/user/login`에 `HTTP_CLIENT_IP`를 붙임. common `UserController.java:496`이 읽어 접속 IP로 씀 (코드로 확인, 요청은 미실행)
- 영향: 로그인 이력의 접속 IP가 거짓이 됨. 기존 경로에서도 되는 일이라 게이트웨이가 새로 만든 문제는 아님. SDK 로그인(`/api/user/login`)은 실제 접속 주소만 씀
- 문서: ADR33-008의 "확인됨"은 SDK 로그인에만 맞음. `ForwardedHeaderTest`의 라우트 테스트는 `X-Forwarded-For`만 단언함
- 권고: 라우트에서 이 헤더를 지움. 화면이 라우트로 로그인하는지 먼저 확인함

### A4. `test_token` 쿠키의 POST는 Origin이 없어도 통과함 (가능성, Low)

- 위치: `JwtAuthenticationFilter.java:104-123`
- ADR-038이 세션 쿠키로 범위를 정한 결과임. 허용하지 않은 Origin은 `CorsWebFilter`가 403으로 막음
- 권고: 고치지 않음. `test_token` 쿠키를 계속 받을지 정할 때 함께 봄

### A5. ASCII가 아닌 로그인 아이디가 깨져서 전달됨 (미확인 가정, Low)

- 위치: `AuthenticationDomainService.java:318-323` (빈 값과 제어 문자만 거절)
- 재현: netty(4.1.135)로 헤더를 만들면 `홍길동`과 `김철수`가 모두 `???`로 나감
- 전제: 한글 로그인 아이디가 실제로 있어야 함. 있는지는 모름
- 권고: 로그인 아이디 형식을 확인하고, ASCII만 쓴다면 그 밖의 글자를 거절함

## 5. 테스트 공백

| 공백 | 테스트 이름 후보 |
|---|---|
| `Connection`에 신원 헤더 이름을 적은 HTTP 요청 (A1) | `CommonJwtAuthenticationTest.Connection에_적은_신원_헤더_유지` |
| 같은 요청의 웹소켓 (A1). 지금은 위조 값도 `user_id` 하나뿐임 | `WebSocketRouteTest.Connection에_적은_신원_헤더_유지` |
| 같은 요청의 `trace_id` (A1) | `TraceIdTest.Connection에_적은_trace_id_유지` |
| 1005, 1006, 9999, 응답 중 오류에 쿼리를 붙인 로그 (A2). AUTH-018은 200과 401만 봄 | `AccessLogTest.오류_로그에_쿼리_없음` |
| 라우트로 온 `HTTP_CLIENT_IP` (A3) | `ForwardedHeaderTest.라우트_HTTP_CLIENT_IP_위조_무시` |

## 6. 따져 봤지만 문제없던 것

- 알고리즘 바꾸기, 서명 없음, 압축, 발급처 섞기: 모두 거절
- 틀린 Bearer나 세션이 다른 쿠키로 내려가지 않음. 검증 결과가 비어도 거절
- 신원 헤더의 대소문자 변형과 중복, 토큰 쿠키가 하위로 새는 것: 막힘
- 예약 경로 우회 (인코딩, 점 조각, 경로 매개변수): 404
- DB 라우트로 클러스터 밖 주소나 게이트웨이 자신을 가리키는 것: 막힘
- `/metrics`: 헬스와 Prometheus만 열리고 상세 정보는 나오지 않음
- SDK 로그인: common 토큰을 확인한 뒤에만 발행하고, common의 오류 문구는 응답에 넣지 않음

## 7. 미확인 가정

| 모르는 것 | 확인 방법 |
|---|---|
| 하위 서비스가 사용자 번호 0인 주문을 받는지 | `bond_order` 소스 |
| 한글 로그인 아이디가 있는지 | 개발 DB 조회 또는 사용자 확인 |
| 화면이 라우트로 common 로그인을 부르는지 | 화면 소스 |
| 운영 키와 클레임이 개발 서버와 같은지 | 납품 때 (기존 미결 Q1) |

## 8. 권고 순서

1. A1: 재현 테스트 → 수정
2. A2: 오류 처리기를 고치는 다음 작업
3. A3, A5: 7절의 확인 뒤
4. A4: 고치지 않음

## 9. 처리 결과 (P3-8)

위 1~8절은 감사 때의 원문임. 이 절만 뒤에 더함.

| ID | 처리 | 확인 |
|---|---|---|
| A1 | 고침. `JwtAuthenticationFilter`가 하위로 보낼 요청의 `Connection`에서 `Upgrade`만 남김 | `CommonJwtAuthenticationTest`, `WebSocketRouteTest`의 `Connection에_적은_헤더_유지` |
| A2 | 고침. `logback-spring.xml`의 로그 형식에서 `HTTP GET "경로?쿼리"`의 `?` 뒤를 지움 | `GatewayErrorLogTest`의 `하위_실패_쿼리_미기록`, `응답_중_오류_쿼리_미기록` |
| A3 | 고침. 라우트로 온 `HTTP_CLIENT_IP`를 지움 | `ForwardedHeaderTest`의 라우트 테스트 |
| A4 | 고치지 않음 (4절의 결론) | 해당 없음 |
| A5 | 고치지 않음 (아래) | 해당 없음 |

- A1의 권고(이름 5개만 빼기)로는 부족했음
  - 따옴표가 든 값은 라이브러리가 다시 나누면서 이름이 되살아나 헤더가 지워짐 (실제 jar로 확인)
  - 그래서 뺄 이름을 고르지 않고, 웹소켓에 필요한 `Upgrade`만 남김
- A2의 권고(처리기에서 문구 빼기)와 다르게 고침
  - 쿼리가 남는 곳이 3군데였음: 예외에 붙는 문구, 응답을 보내던 중의 오류를 남기는 Spring 로그, 같은 예외를 스택째 남기는 reactor-netty 로그
  - 뒤의 2군데는 처리기를 거치지 않으므로, 모든 로그가 지나는 로그 형식에서 지움
- A3을 고쳐도 되는 이유: 화면 로그인은 Next 서버가 common으로 직접 보냄. 토큰이 없는 요청이라 게이트웨이 라우트로는 401임. 화면 로그인을 라우트로 받게 되면 이 처리를 다시 봐야 함
  - auth의 `/api/user/login`, `/api/user/modify`도 이 헤더를 접속 IP로 저장하므로 함께 봄. 토큰을 붙여 라우트로 부르면 `modify`가 접속 IP를 빈 값으로 바꿀 수 있음
- A5를 그대로 두는 이유
  - 로그인 아이디에 어떤 글자를 쓸 수 있는지는 common이 정할 규칙임. 게이트웨이가 막으면 common에서 정상인 사용자가 게이트웨이에서만 막힘
  - 그런 사용자가 있다는 근거가 없고, 있어도 `user_id`는 맞게 감
  - 다시 볼 때: 그런 아이디가 실제로 있다고 확인될 때
