# P3-2 교차 리뷰 — Antigravity

| 항목 | 내용 |
|---|---|
| 작업 | P3-2 (auth JWT 검증, 발급처 판별, 자격 증명 우선순위) |
| 상태 | 2026-12-28 검토 마침. 이미 배포된 코드의 사후 검토. 대상은 r17846과 같은 `6bb5ca6` |
| 결과 | `APPROVE`, 지적 0건 |
| 호출 | 사용자가 직접 실행하고 결과를 전달함. 도구 버전은 모름 |
| 파일 변경 | 없음 (검토 뒤 `git status --short`가 검토 전과 같음) |
| 실행 방법 | Windows 앱에서 모듈 폴더를 열고 아래 요청문을 붙여 넣음. 앞뒤로 `git status --short`를 비교함 |

## 0. 요청문

````markdown
너는 이 저장소(api_gateway, Spring Cloud Gateway Server WebFlux)의 독립 코드 리뷰어다. 다른 리뷰어(Claude)가 검토한 변경을 다시, 독립적으로 검토한다. 파일을 고치지 말고 읽기만 한다.

## 규칙
- 먼저 `AGENTS.md`, `CLAUDE.md`를 읽는다. `../` 상위 폴더 문서, `docs/verification/`, `CLAUDE.local.md`, `application-dev·test·prod.properties`는 열지 않는다.
- 비밀 값(서명 키, 토큰, 비밀번호)과 IP는 출력에 쓰지 않는다.
- 답은 한글, 식별자는 영어. 짧게 쓴다.
- 실행하지 않은 것을 실행했다고 쓰지 않는다. 테스트를 돌릴 수 없으면 "미실행"으로 적는다.
- 실행해도 되는 명령은 아래 `git diff`와 `git show`뿐이다. 파일을 만들거나 고치지 않고, 브랜치를 바꾸지 않는다.

## 실제 diff
`git diff ae4b1d1^ ae4b1d1 -- src`에 해당하는 변경 (13개 파일). 그 뒤 게이트웨이 토큰(ADR-033), 웹 세션 쿠키(ADR-035), 작성 모양 정리로 같은 코드가 바뀌었다. **diff로 의도를 파악하고, 지적은 지금 배포된 소스인 `git show 6bb5ca6:<경로>`를 기준으로 한다.** 아래를 먼저 읽는다.
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/JwtAuthenticationFilter.java`, `WebSessionCookieResolver.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/domain/service/AuthenticationDomainService.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/config/JwtConfig.java`
- 테스트: `src/test/java/com/tradegene/api_gateway/`의 `AuthJwtAuthenticationTest`, `CommonJwtAuthenticationTest`, `GatewayJwtAuthenticationTest`, `SessionCookieAuthenticationTest`, `commandservice/domain/service/AuthenticationDomainServiceTest`

## 승인된 요구
- auth 토큰: HS256, 서명, `exp`, 예상한 `iss`, 양수인 `sub`를 모두 확인함. common 토큰은 HS512만 받고 `iss`가 있으면 거절함
- `alg`는 어느 검증기로 보낼지 고를 때만 쓰고, 고른 검증기가 알고리즘, 서명, 발급처 규칙을 다시 확인함. `none`은 거절. 두 발급처의 `kid`가 같아 `kid`로 구분하지 않음
- `Authorization` Bearer가 먼저임. 헤더가 있는데 형식이 틀리거나 비었으면 쿠키로 내려가지 않고 거절. 같은 헤더나 쿠키가 중복되면 거절
- Bearer가 없으면 웹 세션 쿠키를 먼저 봄. 세션 쿠키가 있으면 다른 쿠키는 보지 않고, 세션이 틀리면 거절
- Bearer 없이 common, auth 쿠키가 함께 오면 거절
- 로그인 아이디를 알 수 없는 auth 토큰은 하위 서비스를 부르기 전에 401, `1001`로 거절
- 거절 사유는 응답에 넣지 않고 접근 로그에만 남김. `Authorization`과 자격 증명 쿠키는 하위로 보내지 않음

## 결정 기록
- `docs/adr/`의 ADR-011, 027, 028, 029, 033, 035

## 실제 테스트 결과
- P3-2 구현 때: 새 `JwtConfigTest` 11건이 구현 전에 실패하는 것을 확인한 뒤, 전체 329건, 실패 0 (로컬)
- 지금 소스(P4-6까지): 전체 1258건, 실패 0

## 이미 알고 있는 것 (다시 지적하지 않아도 됨)
- auth 토큰의 로그인 아이디와 역할 조회는 아직 없어 모두 거절함 (P3-3)
- 개발 서버의 두 발급처는 서명 키가 같음. 그래서 알고리즘과 `iss`로 구분함
- 쿠키 POST의 Origin 확인과 ASCII가 아닌 로그인 아이디는 고치지 않기로 함 (P3-8의 A4, A5)
- 실제 auth 발급 토큰으로는 확인하지 않음

## 볼 것
- 보안: 한 발급처의 토큰이 다른 발급처로 통과하는 길, 자격 증명 우선순위를 빠져나가는 헤더나 쿠키 모양, 검증하지 않은 값이 신원 헤더로 가는 길
- 실패 처리: 어떤 예외든 거절로 끝나는지, 500으로 새거나 통과하는 경우가 있는지
- 로그와 오류 문구: 토큰, 키, 클레임 값이 남는지
- 요구 충족: 테스트가 요구를 정말 증명하는지, 거짓으로 통과할 수 있는지
- 모듈 규칙 위반 (`CLAUDE.md` 3, 4, 7, 8절)

## 출력 형식 (마크다운, 이 형식만)
### 판정
APPROVE / APPROVE WITH COMMENTS / REQUEST CHANGES 중 하나와 한 줄 이유
### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
### 확인했지만 문제 없던 것
### 확인하지 못한 것
````

## 1. Antigravity 검토 원문

도구의 출력을 그대로 옮김.

### 판정
APPROVE — `6bb5ca6` 기준 인증 우선순위·발급처 격리·실패 차단(fail closed)·신원 헤더 교체·로그 비노출·모듈 규칙이 모두 승인된 요구 및 ADR과 일치하며 보안 결함이 확인되지 않음.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| - | - | - | - | 지적 사항 없음 | - |

### 확인했지만 문제 없던 것
- **발급처 교차 검증 방지**: `JwtAuthenticationFilter`는 쿠키 출처(`test_token`→`COMMON`, `jwt_token`→`AUTH`)를 고정하고, `Bearer`는 `AuthenticationDomainService._readHeaderAlgorithm`으로 `alg`(`HS512`/`HS256`/`HS384`)만 분기한 뒤 `JwtConfig.FixedAlgorithmKeyResolver`가 알고리즘을 재강제하고 `zip` 헤더·clock skew(`0`)를 차단함. `common`은 `iss` 포함 시 거절(`_validCommonClaims`), `auth`·`gateway`는 `requireIssuer`로 기대 발급자를 강제해 동일 서명 키 환경에서도 교차 통과 불가 (`JwtConfig.java:158-228`, `AuthenticationDomainService.java:138-183, 265-306`).
- **자격 증명 우선순위 및 중복·오류 차단**: `JwtAuthenticationFilter._resolveCredential`은 `Authorization` 헤더 존재 시 중복(`size != 1`)·비Bearer·빈 값을 즉시 `1001`로 거절해 쿠키로 내려가지 않음. 미존재 시 `WebSessionCookieResolver.resolve`가 세션 쿠키(`next-auth.session-token` / `__Secure-...`, `.0`~`.4`)를 우선 처리하며 http/https 혼용·중복·조각 누락·범위 초과를 모두 `1001`로 거절. 세션 쿠키가 없을 때만 `test_token`·`jwt_token` 단일 여부를 검사함 (`JwtAuthenticationFilter.java:93-129`, `WebSessionCookieResolver.java:30-66`).
- **auth 토큰 미조회 거절 및 신원 헤더 보호**: `AuthenticationDomainService`가 `employeeNumber=null`로 반환한 `auth` 토큰은 `JwtAuthenticationFilter._validIdentity`에서 하위 호출 전 `401`/`1001`로 거절됨. 통과 시 `Authorization`·`CREDENTIAL_COOKIES`·`isSessionCookie` 쿠키·`user_id`·`employee_number`·`HTTP_CLIENT_IP`를 제거/교체하고 `Connection`은 `Upgrade`만 남겨 `RemoveHopByHopHeadersFilter`를 통한 신원/`trace_id` 삭제 우회를 차단함 (`JwtAuthenticationFilter.java:162-224`).
- **실패 처리 및 로그/응답 비노출**: `_parseClaims`·`_decryptSession`·`_readHeaderAlgorithm`의 모든 `RuntimeException` 및 라이브러리 예외가 `DomainException(ERROR_1001)` + `FailureReasonException(사유 코드)`로 변환됨. `GatewayErrorWebExceptionHandler`는 4xx `DomainException`에 대해 응답 `extraMessage`에 고정 오류 문구만 내보내고, 사유 코드만 `RequestAttributes.FAILURE_REASON`으로 `AccessLogFilter`에 전달하며 토큰·서명 키·클레임 값을 로그/응답에 남기지 않음 (`GatewayErrorWebExceptionHandler.java:80-96`, `FailureReasonException.java:7-16`).
- **세션 쿠키 Origin 및 JWE 검증**: 세션 쿠키의 비읽기 메서드(`GET`/`HEAD` 외)와 WebSocket 업그레이드는 `JwtAuthenticationFilter._validOrigin`에서 `Origin` 누락 시 `403`/`1002`로 거절. JWE는 `dir`·`A256GCM`·비압축만 허용하고 `min(exp, iat + 36000)` 및 `iat` 미래 시계 오차(`15`초)를 검증함 (`JwtAuthenticationFilter.java:135-148`, `AuthenticationDomainService.java:186-230`).
- **모듈 규칙(`CLAUDE.md` 3, 4, 7, 8절) 및 테스트**: 계층 의존·스네이크 케이스 신원 헤더·오류 코드(`1001`/`1002`)·이벤트 루프 비블로킹(`JwtConfig._prepare` 기동 시 사전 초기화)·로컬 목 서버 기반 통합/단위 테스트 구성이 규칙에 부합하며, `AuthJwtAuthenticationTest` 등이 `AuthenticationDomainService` 빈 주입까지 검증해 거짓 통과 가능성을 차단함.

### 확인하지 못한 것
- **테스트 직접 실행**: 읽기 전용 검토 규칙(`git diff`·`git show` 외 명령 미실행)에 따라 로컬 테스트 스위트(`1258건`)는 **미실행** (제시된 결과만 참고).
- **실제 운영/개발 서버 토큰 연동**: `application-dev·test·prod.properties` 미열람 및 실제 `auth` 발급 토큰·실제 브라우저 `NextAuth` 세션 쿠키에 대한 동적 검증은 미확인.

## 2. 지적 처리

지적이 없어 고친 코드가 없음. 검토에서 테스트는 실행하지 않음.
