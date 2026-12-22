# P3-1 common JWT 검증 — Antigravity 교차 검토

| 항목 | 내용 |
|---|---|
| 작업 | P3-1 common JWT 검증 (서명·만료·쿠키) |
| 검토 도구 | Antigravity 데스크톱 앱 (Windows, 모델 이름 미기록), 2026-12-22 |
| 호출 | 사용자가 앱에서 모듈 폴더를 열고 Codex와 같은 요청문을 붙여 넣음 → 출력을 메인 세션에 전달 (인증 핵심 변경이라 대상, CLAUDE.md 6절) |
| 읽기 전용 확인 | 메인 세션이 Codex 검토 직전에 저장한 `git status --short`와 Antigravity 결과 수신 뒤 상태를 비교함. 늘어난 항목은 메인 세션이 쓴 `docs/reviews/P3-1-review-codex-20261222.md` 1개뿐임. 그 사이 수정 시각이 바뀐 파일은 그 파일과 `CommonJwtAuthenticationTest.java` 둘뿐이고, 뒤의 것은 같은 시간에 developer가 C1·L4 테스트를 보강하던 파일임 → Antigravity가 바꾼 파일은 없음. 다만 Antigravity가 그 테스트 파일을 보강 도중 상태로 읽었을 수 있음 |
| 입력 4가지 | Codex 요청과 같음 (`docs/reviews/P3-1-review-codex-20261222.md` 머리 표) |
| 이전 검토 | reviewer 재검토 승인, Codex 조건부 승인(C1 낮음) |

## 1. Antigravity 검토 원문

- 앱이 표시한 읽은 파일: `AGENTS.md`, `CLAUDE.md`, git status·diff, untracked 소스 목록, `JwtAuthenticationFilter`, `JwtConfig`, `AuthenticationDomainService`, `AuthenticationService`, `AuthenticationUseCase`, ADR-011·027·028·023, `JwtConfigTest`, `AuthenticationDomainServiceTest`, `CommonJwtAuthenticationTest`(1~494줄)

### 판정
APPROVE — 요구사항(AUTH-001/003/004/005/008/009/019)과 결정(ADR-011/023/027/028)을 충실히 충족하고, 쿠키 제거·알고리즘 고정·zip 차단·예외/로그 비노출까지 안전하게 구현되었습니다.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| 없음 | - | - | - | - | - |

### 확인했지만 문제 없던 것
- **알고리즘 고정 및 zip 차단** (JwtConfig.java L40-L92): `FixedAlgorithmKeyResolver`가 `HS512`가 아닌 `alg`를 키 반환 전 단계에서 `UnsupportedJwtException`으로 거절하며, `setCompressionCodecResolver`가 압축 해제 전 단계에서 `CompressionException`으로 `zip` 헤더를 차단함. `alg: none`은 `parseClaimsJws`가 거절함.
- **서명 키 검증 및 기동 실패 문구** (JwtConfig.java L53-L62): `jwt.common.secret` 없음·빈 값·UTF-8 64바이트 미만을 모두 `IllegalStateException`으로 기동 실패 처리하며, 예외 문구에 키 값이나 길이를 포함하지 않음.
- **클레임 검증 및 예외 비노출** (AuthenticationDomainService.java L56-L101): `exp` 필수, `iss` 금지, `sub` 제어 문자 차단, `userId` 양의 정수(`long` 범위) 검증이 정확함. `RuntimeException`을 원인 예외 없이 `DomainException(ErrorInfo.ERROR_1001)`로 변환해 토큰·클레임·라이브러리 메시지가 응답이나 로그로 새지 않음.
- **자격 증명 우선순위 및 쿠키 제거** (JwtAuthenticationFilter.java L72-L134): `Authorization` 존재 시 중복·비 `Bearer`·빈 값이면 쿠키로 폴백하지 않고 401 `1001` 거절, `Authorization` 미존재 시 `test_token` 1개만 허용. 하위 전달 시 `request.getCookies()` 파싱 결과에서 `test_token`·`jwt_token`을 제외하고 `Cookie` 헤더를 재조립해 파서 불일치로 인한 토큰 유출 경로가 없음.
- **신원 헤더 교체 및 유지** (JwtAuthenticationFilter.java L108-L118): `user_id`·`employee_number`를 대소문자 무시로 제거한 뒤 검증 값 1개씩 재설정하고, `entity_id`·`portfolio_id`는 유지함.
- **WebFlux·필터 순서·아키텍처 규칙**: 블로킹 호출 없음. `Mono.defer`/`Mono.fromCallable`로 예외를 오류 신호로 변환하고 `.switchIfEmpty(Mono.error(...))`로 fail closed를 보장함. 필터 순서(`Ordered.HIGHEST_PRECEDENCE + 10`)가 `ReservedPathFilter` 뒤에서 실행됨. `ArchitectureTest`에서 실제 클래스가 생긴 규칙의 `allowEmptyShould(true)`를 적절히 제거함.
- **테스트 검증력** (`CommonJwtAuthenticationTest`, `JwtConfigTest`, `AuthenticationDomainServiceTest`): 정상/거절 케이스, 신원 헤더 위조, 비정상 쿠키 구분자(R1), 따옴표 쿠키 값, 로그 비노출(`CapturedOutput`)까지 요구사항을 실질적으로 검증함.

### 확인하지 못한 것
- 빌드·테스트 실행: 읽기 전용 검토로 Gradle 빌드 및 테스트(`gradlew.bat --offline build`)는 **미실행** (전달받은 로컬 테스트 결과 248건 / 실패 0 기준으로 검토).
- 서명 키 전용 파일(`src/main/resources/jwt-key-*.properties`, `application-local*.properties`) 및 `docs/verification/`은 규칙상 열람하지 않음.
- `dev`·`test`·`prod` 프로필 실제 기동 및 개발 서버에서의 실제 common 토큰 검증 결과는 미확인.

- 원문의 파일 링크(`file:///…`)는 로컬 경로라 파일 이름·줄만 남김 (내용 변경 없음)

## 2. 지적 처리

- 지적 없음. 통합 처리표 = `P3-1-review-codex-20261222.md` 2절
- "따옴표 쿠키 값" 검증력 평가는 developer가 C1·L4 테스트를 보강하던 도중의 테스트 파일을 읽은 결과일 수 있음 → 보강 완료 뒤 실제 테스트 결과로 판단함 (Codex C1 재검토와 함께)
