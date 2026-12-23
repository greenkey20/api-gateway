# ADR-030 Bearer 토큰 발급처 판별 — 서명 확인 전 헤더 `alg`로 경로만 고름

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-22 |
| 결정자 | 사용자 (선택지 A) |
| 관련 | P3-2, ADR-011 (자격 증명 출처), ADR-027 (jjwt·알고리즘 고정), `docs/ai-context/patterns.md` PAT-019·020 |

## 1. 배경 (Context)

- 쿠키는 이름으로 발급처를 앎: `test_token` = common, `jwt_token` = auth (ADR-011)
- `Authorization: Bearer`는 이름이 없음 → 토큰만 보고 common용·auth용 `JwtParser` 중 하나를 골라야 함
- 두 발급처 토큰 헤더의 `kid`가 같아 kid로 구분할 수 없음 (확인됨(소스), `docs/ai-context/auth.md`)
- 개발·테스트·운영 설정 파일상 두 발급처 서명 키가 같음 (확인됨(소스), P3-2 설정 파일 해시 비교) → "서명이 맞는 쪽이 발급처"로는 구분되지 않음
- 두 발급처의 차이 = 알고리즘(common HS512, auth HS256)과 `iss`(common 없음, auth 필수) (PAT-019·020)

## 2. 결정 요인 (Decision Drivers)

- 보안: 공격자가 헤더 `alg`를 바꿔 다른 발급처 규칙으로 통과하는 일(alg 혼동)이 없어야 함
- 운영: 실패 원인이 한 경로로만 나와야 원인을 가르기 쉬움
- 성능: 서명 확인은 CPU 계산뿐이라 크게 걸리지 않음

## 3. 대안 (Alternatives)

### A. 헤더 `alg`로 경로만 고름 (선택)
- 서명 확인 전에 토큰 첫 부분(헤더)을 Base64URL·JSON으로 읽어 `alg`가 정확히 `HS512` → common용, `HS256` → auth용, 그 밖·읽기 실패 → 401
- 장점: 확인 1번, "Bearer는 alg로 발급처를 고른다"가 코드 한 곳에 보임
- 단점: 서명 확인 전에 믿을 수 없는 입력(헤더)을 읽는 코드가 생김

### B. 차례로 시도 (common → 실패하면 auth)
- 장점: 헤더를 따로 읽는 코드가 없음
- 단점: 실패할 때 확인 2번, common 실패와 auth 실패 원인이 겹침

## 4. 결정 (Decision)

- A 채택
- 읽은 `alg`는 경로 선택에만 씀. 고른 `JwtParser`가 알고리즘 고정(`FixedAlgorithmKeyResolver`)·서명·`exp`를 다시 강제하고, common 경로는 `iss`가 있으면 거절, auth 경로는 `iss` = `jwt.auth.issuer`를 요구 (ADR-031)
- 헤더 해석 실패(점 없음·Base64URL 아님·JSON 객체 아님·`alg` 없음·문자열 아님·대소문자 다름)는 모두 401 `1001`, 원인 예외를 응답·로그에 넣지 않음
- 위치 = `AuthenticationDomainService` (`_readHeaderAlgorithm`·Bearer 분기)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- `alg`를 바꿔도 고른 경로의 고정 알고리즘·`iss` 규칙에 걸려 다른 발급처 규칙으로 통과할 수 없음 (두 키가 같아도)
- 실패 원인이 한 경로에서만 나옴

### 감수할 것 (Negative)
- 헤더 JSON을 게이트웨이(Jackson)와 jjwt가 따로 읽음 → 같은 키 2개·뒤에 붙은 문자처럼 두 해석이 다를 수 있는 입력이 있으나, 고른 `JwtParser`가 다시 검사하므로 통과로 이어지지 않음

### 남은 위험 (Risks)
- 발급처가 늘거나 두 발급처가 같은 알고리즘을 쓰게 되면 `alg`만으로 구분할 수 없음 → 7절

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR30-001 | common 토큰을 Bearer로 | common 규칙으로 통과 | 통과 (로컬 12/23, `AuthJwtAuthenticationTest`) |
| ADR30-002 | auth 토큰을 Bearer로 | auth 규칙으로 검증 (P3-3 전에는 사번 없음으로 401) | 통과 (로컬 12/23, DomainService 단위 + HTTP 401) |
| ADR30-003 | 헤더 `alg` = HS384·`none`·RS256·소문자·숫자, 헤더가 깨짐·JSON 아님·`alg` 없음 | 401 `1001` | 통과 (로컬 12/23, 단위·HTTP) |
| ADR30-004 | 헤더만 바꾼 교차 토큰 (auth 토큰 헤더를 HS512로, common 토큰 헤더를 HS256으로) | 401 | 통과 (로컬 12/23, 단위) |
| ADR30-005 | 두 발급처 키가 같을 때 Bearer 교차 (같은 키 HS512 auth 모양, 같은 키 HS256 common 모양) | 401 (`iss` 규칙) | 통과 (로컬 12/23, `AuthenticationDomainServiceTest` `키가_같을_때_교차_거절`) |
| ADR30-006 | 실제 auth·common 발급 토큰을 Bearer로 | 위와 같음 | 미확인 (서버 미확인) |

## 7. 다시 검토할 조건

- 발급처가 셋 이상이 되거나 두 발급처가 같은 알고리즘을 쓰게 될 때
- 발급처가 토큰에 구분 가능한 `kid`·`iss`를 넣게 될 때 (그것으로 고르는 편이 명확)

## 8. 참고 (References)

- `commandservice/domain/service/AuthenticationDomainService`, `infrastructure/config/JwtConfig`
- RFC 7515 4.1.1 (`alg` 헤더), RFC 8725 3.1 (알고리즘 검증)
- `guide/authentication.md` 3절
