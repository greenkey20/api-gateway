# P4-2 교차 리뷰 — Antigravity

| 항목 | 내용 |
|---|---|
| 작업 | P4-2 (라우트 등록, 수정, 취소 관리 API) |
| 상태 | 2026-12-28 검토 마침. 배포(r17845) 뒤의 사후 검토 |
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
`git diff 43228df 33d6a73 -- src`에 해당하는 변경 (75개 파일). 작업 폴더에는 이 뒤의 P4-3, P4-6 변경이 있으므로 소스는 `git show 33d6a73:<경로>`로 읽는다. 아래를 먼저 읽는다.
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/AdminAuthenticationFilter.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/web/ApiController.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/application/service/ApiService.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/domain/service/ApiDomainService.java`, `RouteDomainService.java`, `AuthenticationDomainService.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/database/ApiRepository.java`
- `src/main/java/com/tradegene/api_gateway/exception/GatewayErrorWebExceptionHandler.java`
- `src/main/resources/application.properties`

## 승인된 요구
- REG-001: 정상 등록 → 성공 응답(`ApiResponse`), `cancel_yn` = N, 등록/수정 기록 칸 4개가 채워짐
- REG-002: 필수 칸이 없으면 400, `0001`, `extraMessage`에 칸 이름. 형식이나 값이 틀리면 400, `0003`
- REG-003: 같은 `http_method`, `request_path`의 활성 행이 있으면 400, `0002`
- REG-004: 수정 → 값이 바뀌고 `last_modified_*` 갱신
- REG-005: 취소 → `cancel_yn` = Y, 라우팅에서 빠짐
- REG-007: 검증된 로그인 아이디가 없는 저장은 거절하고 `unknown`으로 저장하지 않음
- 한 서비스에 서비스 단위와 API 단위 등록을 섞지 않음 (ADR-036)

## 승인된 계획의 요점
- 관리 API는 `gateway.admin.enabled=false`가 기본값이고, 꺼져 있으면 404
- 켜면 `Authorization` Bearer의 common 토큰만 받음. 쿠키만 있으면 403, 토큰이 없거나 틀리면 401
- 저장은 트랜잭션 안에서 표를 잠근 뒤 검사하고, 저장이 끝난 뒤 라우트를 다시 읽음
- 저장할 때의 검사와 적재할 때의 검사는 같은 메서드를 씀

## 결정 기록
- `docs/adr/`의 ADR-002, 010, 014, 016, 017, 018, 019, 036, 039

## 실제 테스트 결과
- `./gradlew --offline build`: 1151건, 실패 0, 건너뜀 1

## 이미 알고 있는 것 (다시 지적하지 않아도 됨)
- `api_id`에 소수를 보내면 정수로 바뀜. 기존 서비스와 같아 그대로 둠 (Codex R1, 기각)
- 관리자 역할 확인은 아직 없음. P4-5, P4-9에서 넣고, 그 전에는 관리 API를 켜지 않음
- 다른 인스턴스로의 반영은 이 뒤의 P4-6에서 넣음
- 개발 서버에서 관리 API를 켜서 확인하지 않음

## 볼 것
- 보안: 관리 API 인증을 빠져나갈 경로(인코딩, `;`, 대소문자, 메서드), 꺼져 있을 때 닿는 경로가 있는지, 로그에 토큰이나 본문이 남는지
- 데이터: 동시 등록과 수정, 잠금 순서와 교착, 트랜잭션 경계, 저장은 됐는데 다시 읽기가 실패한 경우
- 요구 충족: 테스트가 요구를 정말 증명하는지, 거짓으로 통과할 수 있는지
- WebFlux: 이벤트 루프 블로킹, 구독되지 않는 `Mono`, 제한 시간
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

도구의 출력을 그대로 옮김. 원문에 있던 내 PC 파일 링크는 파일 이름만 남김.

### 판정
APPROVE — 관리 API 인증(`AdminAuthenticationFilter`), 트랜잭션·표 잠금 경계(`ApiService`, `ApiDomainService`), 저장 후 라우트 재적재(`ApiController`, `RouteService`), 요구사항(REG-001~005, REG-007, ADR-036) 및 모듈 규칙(3·4·7·8절)에 결함이 없습니다.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| - | - | - | - | 지적 사항 없음 | - |

### 확인했지만 문제 없던 것
- **보안(우회·비활성화·로그)**:
  - `AdminAuthenticationFilter.java`가 `RequestMappingHandlerMapping`과 동일한 `PathPatternParser`로 `/api/**`를 검사하고 `/api/user/login`만 예외로 두어 퍼센트 인코딩(`/%61pi/...`), 세미콜론(`/api;x=1/...`), 대소문자, HTTP 메서드 우회를 차단함 (`CorsConfig`가 `Ordered.LOWEST_PRECEDENCE - 1`로 먼저 실행되어 preflight·Origin 검사와 충돌 없음).
  - `Authorization` Bearer `common` 토큰만 허용(쿠키만 있으면 `403·1002`, 토큰 누락·형식 오류·서명/만료 실패·`auth`/`gateway` 토큰은 각각 `401·1001` 또는 `403·1002`)하며, `employee_number`·`user_id` 요청 헤더는 신뢰하지 않고 검증된 토큰의 `sub`를 Reactor Context(`RequestAttributes.EMPLOYEE_NUMBER`)로 전달함.
  - `application.properties` 기본값이 `gateway.admin.enabled=false`이며, 꺼져 있으면 `ApiController.java`와 `AdminAuthenticationFilter` 빈이 생성되지 않아 `404·1003`으로 응답함.
  - `GatewayErrorWebExceptionHandler.java`와 `AccessLogFilter.java`는 토큰·요청 본문·입력값을 로그나 `extraMessage`에 남기지 않음(`ServerWebInputException`도 필드명만 노출).
- **데이터·동시성·트랜잭션·재적재**:
  - `ApiService.java`의 `@Transactional` 안에서 `ApiDomainService.java`가 등록·수정·취소 모두 첫 단계로 `ApiRepository.java`의 `LOCK TABLE tagw.apis IN SHARE ROW EXCLUSIVE MODE`를 수행한 뒤 조회·검증·저장하므로 잠금 순서 역전 교착이 없고, 단순 `SELECT`(`RouteDomainService.load()`)는 대기하지 않음.
  - `ApiDomainService`가 적재와 동일한 `RouteDomainService.java`의 `findFormatViolation`·`findConflictViolation`을 사용하고 마지막 활성 행 취소를 막아 적재 불가 상태 저장을 방지함.
  - `ApiController._saveAndReload`가 트랜잭션 바깥에서 `save.timeout(timeout)` 후 커밋 완료 시점에 `routeUseCase.reload()`를 호출하므로 시간 초과 시 DB 롤백되고, 적재 실패 시에는 저장을 유지한 채 `503·1008`을 반환함.
  - `AuditConfig.java`가 Reactor Context에서 `EMPLOYEE_NUMBER`를 읽어 KST 마이크로초 단위로 기록 칸 4개를 채우고, 아이디가 없으면 대체값 없이 `0001`로 거절함.
- **WebFlux·테스트·모듈 규칙**:
  - 요청 경로에 블로킹 호출이 없으며, `RouteDomainService.java`의 메모리 라우트 교체(`synchronized replace`)는 `Schedulers.boundedElastic()` 위에서 실행됨.
  - `AdminAuthenticationTest.java`, `ApiControllerTest.java`, `ApiManagementTest.java`, `ApiTransactionTest.java`, `ApiControllerTimeoutTest.java`, `ApiControllerLockTimeoutTest.java`, `ApiDomainServiceTest.java`, `UserLoginDisabledTest.java`가 실제 PostgreSQL(Docker)·`RANDOM_PORT`·`Schedulers.parallel()`(BlockHound 검출 대상) 기반으로 요구사항과 동시성·타임아웃·롤백을 검증함.
  - 계층 의존 방향, `@Service`/`@Component`, `_` private 메서드, `BaseEntity`, `MapperUtil`, `ApiResponse` 등 `CLAUDE.md` 3·4·7절 규칙 준수.

### 확인하지 못한 것
- 테스트 실행: **미실행** (규칙상 `git diff`·`git show` 외 명령 미실행, 제시된 결과 `./gradlew --offline build` 1151건 실패 0 건너뜀 1을 직접 재실행하지 않음).
- 개발 서버 환경에서 `gateway.admin.enabled=true` 기동 및 실제 호출 동작(서버 미확인).

## 2. 지적 처리

지적이 없어 고친 코드가 없음. 검토에서 테스트는 실행하지 않음.
