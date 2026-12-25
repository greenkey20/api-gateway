# ADR-028 인증 필터 형태·순서 — 전역 필터 1개, 예약 경로 필터 바로 뒤

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-22 |
| 결정자 | 사용자 (추천안 선택) |
| 관련 | P3-1, ADR-011 (자격 증명 출처), ADR-022 (요청 기록 위치), ADR-024 (예약 경로 필터), ADR-026 (인증 생략 경로, 제안), C-8 (중첩 `Config` 클래스) |

## 1. 배경 (Context)

- JWT 검증을 어디에 둘지 정해야 함: 라우트마다 켜는 필터 / 모든 라우트에 걸리는 전역 필터 / 웹 필터
- 라우트는 P4에서 관리 API로 늘어남 → 라우트 정의에서 인증을 빠뜨릴 수 있는 구조면 인증 없이 하위로 가는 경로가 생김
- 전역 필터는 지금 `ReservedPathFilter`(`HIGHEST_PRECEDENCE`) 하나 (확인됨(소스)). `BlockHoundDetectionTest`의 테스트용 필터가 `HIGHEST_PRECEDENCE + 1`을 씀 (확인됨(소스))
- 라우트별 필터 설정용 중첩 `Config` 클래스는 ArchUnit final 필드 규칙과 충돌 가능 (C-8)

## 2. 결정 요인 (Decision Drivers)

- 보안: 인증이 기본, 빠뜨릴 수 없음 (fail closed)
- 기존 결정 정합: ADR-026(제안) "표시 없는 경로는 인증", ADR-024 전역 필터 선례
- 운영 복잡성: 라우트가 늘어도 한 곳

## 3. 대안 (Alternatives)

### A. 전역 GlobalFilter 1개 (선택)
- 장점: 모든 라우트에 자동 적용, 라우트 정보(metadata)를 읽을 수 있음
- 단점: 인증 생략 경로가 생기면 필터 안에 분기가 필요

### B. 라우트별 GatewayFilterFactory
- 장점: 라우트마다 켜고 끔
- 단점: 라우트 정의에서 빠뜨리면 인증 없이 통과, 중첩 `Config` 클래스 충돌 (C-8)

### C. 웹 필터 (WebFilter)
- 장점: 관리 API·actuator까지 덮음
- 단점: 관리 경로 인가(ADR-010)·헬스 경로와 충돌, 라우트 정보를 쓸 수 없음

## 4. 결정 (Decision)

- A 채택. `JwtAuthenticationFilter` (`commandservice/infrastructure/adapter/gateway`, `GlobalFilter` + `Ordered.HIGHEST_PRECEDENCE + 10`)
- 실행 순서: CORS·`trace_id`·접근 로그(웹 필터, ADR-016·022) → `ReservedPathFilter` → `JwtAuthenticationFilter` → 라우트별 필터 → 라우팅. `+1`은 테스트 필터 자리, `+20`·`+30`은 P4 권한·사용량 제한 자리로 남김
- 의존: 필터 → `AuthenticationUseCase`(ports/in) → `AuthenticationService` → `AuthenticationDomainService` (ADR-015 규칙)
- 실패는 모두 `Mono.error(DomainException(ERROR_1001))` → 기존 전역 예외 처리기에서 401 (ADR-022). 응답에 실패 사유를 넣지 않음 (사유는 P3-5 접근 로그)
- 인증 생략 경로는 만들지 않음 (ADR-026 채택 때 필터 맨 앞 한 곳에 라우트 metadata 분기를 추가하는 방식만 정해 둠)
- 전역 필터는 라우트에 맞은 요청에만 걸림 → 관리 API·`/metrics`는 대상이 아님 (관리 경로 인가 = ADR-010, 별도 작업)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 새 라우트는 설정 없이 인증됨, 중첩 `Config` 충돌(C-8)이 이번에는 생기지 않음

### 감수할 것 (Negative)
- 인증이 필요 없는 라우트가 생기면 필터 분기 추가 필요 (ADR-026)

### 남은 위험 (Risks)
- 라우트별 필터는 순서 값이 커서 인증 필터 뒤에 실행됨 (가정) → 라우트 정의가 신원 헤더를 다시 넣을 수 있음 → P4 동적 라우트 등록 검증에서 신원 헤더를 바꾸는 필터를 금지해야 함
- Spring Cloud Gateway 기본 라우팅 필터 순서 값은 라이브러리 소스로 확인하지 않음 (가정)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR28-001 | 예약 경로 + 토큰 없음 | 404 `1003` (예약 경로 필터가 먼저) | 통과 (로컬 12/22, 248건 / 실패 0) `ReservedPathFilterTest` 예약 경로 경우(토큰 없이 요청) |
| ADR28-002 | 일반 라우트 + 토큰 없음 | 401 `1001`, 하위 0건 | 통과 (로컬 12/22, 248건 / 실패 0) `CommonJwtAuthenticationTest` AUTH-005 |
| ADR28-003 | ArchUnit 의존 규칙 | 통과 | 통과 (로컬 12/22, 248건 / 실패 0) `ArchitectureTest` 21건 |

## 7. 다시 검토할 조건

- ADR-026이 채택될 때 (생략 분기 추가)
- 라우트별로 서로 다른 발급처·인증 방식이 필요해질 때

## 8. 참고 (References)

- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/ReservedPathFilter.java`
- `src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java`
