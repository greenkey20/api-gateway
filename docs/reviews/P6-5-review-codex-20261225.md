# P6-5 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | P6-5 (인증과 신원 헤더 교체 보안 감사) |
| 검토 도구 | Codex CLI (버전은 기록해 두지 않음), 2026-12-25 |
| 입력 | 감사 보고서([P6-5-security-audit-20261225.md](P6-5-security-audit-20261225.md) 1~8절), 기준 커밋 24fc2a3의 소스 사본, 라이브러리 jar |
| 횟수 | 같은 요청문으로 2번 |

- 원문에서 바꾼 것: 파일 링크 앞의 임시 폴더 경로만 뺌

## 0. 요청문

````markdown
너는 이 폴더에 든 API Gateway(Spring Cloud Gateway Server WebFlux 4.3.5, Spring Boot 3.5.16, Java 17)의 독립 보안 검토자다. 다른 AI(Claude)가 인증과 신원 헤더 교체를 감사했고, 그 보고서가 `report.md`에 있다.

목적은 보고서가 맞는지 채점하는 것이 아니라, **보고서가 놓친 인증, 신원 헤더 문제를 찾는 것**이다. 감사와 검토를 모두 같은 회사의 모델이 해서 같은 것을 놓쳤을 수 있다.

## 규칙
- 파일을 고치지 말고 읽기만 한다. 현재 폴더 밖의 파일은 열지 않는다. 네트워크, MCP, 앱 도구는 쓰지 않는다.
- 비밀 값(서명 키, 토큰, 비밀번호)과 IP는 출력에 쓰지 않는다.
- 답은 한글, 식별자는 영어. 짧게 쓴다.
- 실행하지 않은 것을 실행했다고 쓰지 않는다. 라이브러리 동작은 `lib/`의 jar를 `javap -p -c -cp`로 열어 확인하고, 확인하지 못했으면 그렇게 적는다.

## 순서 (꼭 지킬 것)
1. `report.md`를 열지 않고 `src/main`과 `lib/`를 먼저 스스로 검토해 의심되는 점을 모은다.
2. 그다음 `report.md`를 읽고, 거기에 없는 것만 "놓친 것"으로 남긴다.
3. 남은 것마다 코드로 반박해 본다. 경로가 성립하지 않으면 버린다.

## 꼭 끝까지 읽을 파일 (순서 1에서)
- SDK 로그인과 발행: `UserDomainService`, `GatewayTokenDomainService`, `CommonClientImpl`, `UserController`
- 토큰과 세션: `AuthenticationDomainService`, `JwtConfig`, `JwtAuthenticationFilter`, `WebSessionCookieResolver`
- Origin과 CORS: `CorsConfig`
- 로그와 오류 응답: `AccessLogFilter`, `TraceIdFilter`, `GatewayErrorWebExceptionHandler`
- 라우트: `RouteDomainService`, `RouteCacheStoreImpl`, `ReservedPathFilter`, `RouteDeadlineFilter`
- 라이브러리: `lib/`의 `RemoveHopByHopHeadersFilter`, `HttpHeadersFilter`, `NettyRoutingFilter`, `WebsocketRoutingFilter`

출력이 잘리면 나눠서 다시 읽는다. 읽지 못한 파일은 "확인하지 못한 것"에 적는다.

## 폴더
- `src/main`, `src/test`: 커밋 24fc2a3의 소스 (구조 규칙 테스트와 설정 파일은 뺌)
- `RULES.md`: 지킬 규칙 (인증과 신원, 기존 시스템과의 약속, 코드, 테스트)
- `docs/adr`, `guide`: 결정 기록과 설명 문서
- `lib/`: 실제로 쓰는 라이브러리 jar

뺀 설정 파일에서 관련 있는 값: `server.forward-headers-strategy=none`, 기본 필터는 `DedupeResponseHeader`(CORS 응답 헤더) 1개, 라우트 전체 시간 제한 130초, 요청 헤더 최대 32KB, `/metrics`는 health와 prometheus만 노출, 라우트는 설정 파일에서 읽음(DB 라우트는 아직 꺼짐), SDK 로그인은 기본 꺼짐(개발 서버에서만 켬).

## 배경
- 요청 흐름: `trace_id` 부여 → JWT나 세션 쿠키 검증 → `user_id`, `employee_number`를 검증한 값으로 교체 → 하위 서비스로 전달 (HTTP와 웹소켓)
- 하위 서비스는 신원 헤더를 그대로 믿는다. 헤더 이름은 대소문자를 가리지 않고 읽고, `user_id`가 없거나 숫자가 아니면 0으로 읽는다.
- 12/28에 Python SDK 연동 테스트가 있다.

## 볼 것
1. 신원: 로그인하지 않고 통과하거나, 다른 사용자의 `user_id`, `employee_number`로 하위에 도착하는 길. 헤더 이름 변형(밑줄과 하이픈, 공백, 중복), 요청 해석 차이(`Content-Length`와 `Transfer-Encoding`, HTTP/2 전환), 웹소켓 연결까지
2. 토큰과 세션: 알고리즘, 키, 발급처, 만료, 클레임 자료형, JWE 해독, 쪼갠 쿠키 합치기, 쿠키 해석 차이
3. 경로: 인증 필터가 돌지 않는 요청, 게이트웨이와 하위가 경로를 다르게 읽는 경우, 예약 경로
4. 응답 방향: 하위 서비스의 응답 헤더(`Set-Cookie` 등)나 오류가 인증에 주는 영향
5. 동시성과 자원: 요청 사이에 신원이 섞이는 길, 인증 전에 서버 자원을 많이 쓰게 하는 요청
6. SDK 로그인: 응답 확인, 발행, 로그
7. 테스트가 이름과 달리 증명하지 못하는 것 (위 문제에 관련된 것만)

## 이미 정했거나 알고 있어 적지 않을 것
- 토큰을 만료 전에 막을 수 없음, 웹소켓은 연결할 때만 확인, 9999 응답의 예외 문구, ERROR 로그의 내부 주소, GET의 Origin, 로그인 횟수 제한 없음, auth 토큰은 모두 거절, 역할별 API 권한 없음, `JwtConfig` 기동 오류 문구에 키 값이 나올 가능성(수정 중), `report.md`의 A1~A5
- 단, A1~A5의 설명이 틀렸거나 영향이 더 크면 "보고서에서 고칠 것"에 적는다.

## 출력 형식 (마크다운, 이 형식만)
### 결론
한 줄. 12/28 전에 고쳐야 할 새 문제가 있는지
### 놓친 것 (중요한 것부터 최대 7개, 없으면 "검토한 범위에서 찾지 못함")
| ID | 심각도(High/Medium/Low) | 확실함(확인함/가능성) | 파일:줄 | 재현 조건 | 영향 | 권고 |
### 보고서에서 고칠 것
### 따져 봤지만 문제없던 것 (근거 파일:줄)
### 확인하지 못한 것
### 끝까지 읽은 파일
이름만 나열
````

## 1. Codex 검토 원문

### 1-1. 첫 번째

#### 결론
12/28 전에 고쳐야 할 **새 High/Medium 문제는 검토한 범위에서 확인하지 못했습니다**.

#### 놓친 것 (중요한 것부터 최대 7개, 없으면 "검토한 범위에서 찾지 못함")
검토한 범위에서 찾지 못함

#### 보고서에서 고칠 것
- **A1 영향 표현:** `Connection`에 `user_id`를 넣으면 게이트웨이가 검증한 신원이 사라져 하위 서비스가 `user_id=0`으로 처리할 수 있다는 경로는 보고서대로입니다. 다만 이는 다른 사용자의 신원으로 바뀌는 경로가 아니라, 신원 헤더가 제거되는 경로입니다. 보고서가 적은 Medium 영향은 “0 사용자 요청의 업무 처리 여부 미확인”이라는 조건을 함께 유지해야 합니다.
- **A1 근거 표기:** `RemoveHopByHopHeadersFilter`의 동작을 이 검토에서 `spring-cloud-gateway-server` JAR 바이트코드로 재확인하지 못했습니다. 라이브러리 동작에 대한 보고서의 재현 결과를 이 검토의 독립 확인 결과로 취급하지 마세요.

#### 따져 봤지만 문제없던 것 (근거 파일:줄)
- 신원 헤더 이름의 대소문자 변형과 중복은 제거 후 검증 값으로 다시 설정됩니다. [JwtAuthenticationFilter.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/JwtAuthenticationFilter.java:165)
- Bearer와 세션 쿠키 선택은 실패 시 다른 자격 증명으로 내려가지 않으며, 세션 쿠키 조각은 연속 번호와 중복을 검사합니다. [JwtAuthenticationFilter.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/JwtAuthenticationFilter.java:88), [WebSessionCookieResolver.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/WebSessionCookieResolver.java:37)
- JWT 발급처별 검증기와 JWE 세션 검증에서 알고리즘, 발급자, 만료, 클레임을 검사합니다. [AuthenticationDomainService.java](src/main/java/com/tradegene/api_gateway/commandservice/domain/service/AuthenticationDomainService.java:141), [JwtConfig.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/config/JwtConfig.java:82)
- 예약 경로 검사가 인증 필터보다 먼저 실행됩니다. [ReservedPathFilter.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/ReservedPathFilter.java:29), [JwtAuthenticationFilter.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/JwtAuthenticationFilter.java:83)

#### 확인하지 못한 것
- `RemoveHopByHopHeadersFilter`의 바이트코드 동작과 A1의 라이브러리 재현은 이 검토에서 독립적으로 확인하지 못했습니다.
- 포함된 `lib/`에는 Netty HTTP/1 디코더 JAR이 있지만 HTTP/2 처리 경로를 검증할 JAR은 확인되지 않아, HTTP/2 전환 때의 요청 해석 차이는 판단하지 않았습니다.
- 실행 테스트는 하지 않았습니다.

### 1-2. 두 번째

#### 결론
보고서에 없는 새 결함은 찾지 못했습니다. 12/28 전 조치 대상으로 남는 것은 기존 A1입니다.

#### 놓친 것 (중요한 것부터 최대 7개, 없으면 "검토한 범위에서 찾지 못함")
검토한 범위에서 찾지 못함.

#### 보고서에서 고칠 것
없음.

#### 따져 봤지만 문제없던 것 (근거 파일:줄)
- 인증 필터에서 자격 증명이 없거나 중복되면 거절하고, 인증된 값으로 신원 헤더를 교체합니다. 쿠키는 같은 파싱 결과로 걸러 하위에 전달합니다. [JwtAuthenticationFilter.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/JwtAuthenticationFilter.java:88)
- 설정 파일 라우트도 예약 경로 필터와 인증 필터를 거칩니다. DB 라우트는 제한된 서비스 경로와 `StripPrefix`만 만듭니다. [ReservedPathFilter.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/ReservedPathFilter.java:30), [RouteCacheStoreImpl.java](src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/RouteCacheStoreImpl.java:121)
- `NettyRoutingFilter`와 `WebsocketRoutingFilter` 모두 `HttpHeadersFilter.filterRequest`를 거칩니다. `RemoveHopByHopHeadersFilter`는 `Connection`에 적힌 헤더도 제거하므로 A1 경로는 성립합니다. `HttpObjectDecoder` 바이트코드에서는 HTTP/1.1의 `Content-Length`와 `Transfer-Encoding` 동시 사용을 거절하는 처리를 확인했습니다.

#### 확인하지 못한 것
- 폴더 밖의 앞단 프록시가 HTTP/2 요청을 게이트웨이에 전달하는 방식과 실제 배포 경로.
- 하위 서비스가 `user_id=0` 요청을 업무상 허용하는지. 하위 서비스 소스가 대상에 없습니다.
- 실제 배포 설정의 라우트 값과 운영 동작. 게이트웨이를 띄워 요청을 보내지는 않았습니다.

#### 끝까지 읽은 파일
- `UserDomainService.java`
- `GatewayTokenDomainService.java`
- `CommonClientImpl.java`
- `UserController.java`
- `AuthenticationDomainService.java`
- `JwtConfig.java`
- `JwtAuthenticationFilter.java`
- `WebSessionCookieResolver.java`
- `CorsConfig.java`
- `AccessLogFilter.java`
- `TraceIdFilter.java`
- `GatewayErrorWebExceptionHandler.java`
- `RouteDomainService.java`
- `RouteCacheStoreImpl.java`
- `ReservedPathFilter.java`
- `RouteDeadlineFilter.java`
- `RemoveHopByHopHeadersFilter` (jar)
- `HttpHeadersFilter` (jar)
- `NettyRoutingFilter` (jar)
- `WebsocketRoutingFilter` (jar)

## 2. 지적 처리

| 지적 | 처리 |
|---|---|
| A1의 영향: 다른 사용자로 바뀌는 것이 아니라 신원 헤더가 빠지는 것 | 채택. 보고서 A1의 영향에 이미 그렇게 적혀 있음 |
| A1의 라이브러리 동작을 첫 번째 검토에서 확인하지 못함 | 두 번째 검토가 jar로 확인함. P3-8에서 재현 테스트로 다시 확인함 |
| 새 결함 | 두 번 모두 없음 |
