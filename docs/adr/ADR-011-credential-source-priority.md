# ADR-011 자격 증명 출처 우선순위 — Bearer 우선, 쿠키 둘이 함께 오면 거절

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-14 |
| 결정자 | 사용자 (architect 추천안 승인) |
| 보완 | 2026-12-15 사용자 결정 — `Authorization` 형식 오류·빈 값·검증 실패는 쿠키로 내려가지 않고 거절, 이 ADR 순서는 일반 업무 경로에 적용 (관리 경로는 ADR-010 4절 먼저) (교차 검토 `docs/reviews/ADR-010-013-review-codex-20261214.md` 지적 5). 2026-12-22 사용자 결정 (P3-1 D5) — 중복 `Authorization`·같은 이름 쿠키 → 401 `1001`. 2026-12-23 — 게이트웨이 토큰(HS384)도 `Authorization: Bearer`로 받음, 순서는 같음 (ADR-033). 2026-12-24 — Bearer 다음에 웹 세션 쿠키를 봄. 세션 쿠키가 있으면 `test_token`·`jwt_token`은 보지 않음 (ADR-035, 구현은 P3-7). 상태·기존 결정 변경 없음 |
| 관련 | 이슈 #5 (P1-4)·#11 (P3-2, AUTH-010), open-questions Q3·Q7, ADR-010, `docs/ai-context/auth.md` 4절 |

## 1. 배경 (Context)

- 발급처 2곳: common(쿠키 `test_token`, HS512, `sub` = 사번·`userId`·`roles`), auth(쿠키 `jwt_token`, HS256, `sub` = userId·`iss`, 사번·역할 없음). 헤더 `kid`가 같아 kid로 구분 불가 (CLAUDE.md 3절)
- 두 쿠키가 함께 올 때 어느 쪽을 쓸지 정하지 않음 (Q7, AUTH-010 "결정 필요")
- 확인됨(소스)
  - 두 쿠키 모두 Domain 없음(host-only), Path `/` → 같은 호스트에서 둘 다 받았다면 게이트웨이 경로에도 함께 실려 옴 — common `UserController.java:582-593`, auth `UserController.java:288-299`·`WooriSSOController.java:102-113`·`SSOController.java:141-152`
  - common 토큰 유효 1시간, 쿠키 Max-Age 1일 → 만료된 `test_token`이 남을 수 있음 (`JwtProvider.java:17`)
  - common 필터는 `Authorization: Bearer` 먼저, 없을 때만 `test_token` 쿠키 — `common/…/JwtAuthenticationFilter.java:38-52`. `"Bearer "`로 시작하지 않는 `Authorization`은 무시하고 쿠키로 감, Bearer 토큰이 있으면 검증에 실패해도 쿠키로 다시 가지 않음
- 보고됨: 12/11 브라우저에 두 쿠키 모두 없음. 1/8 테스트 클라이언트는 토큰을 직접 받음
- 모름: 실제로 두 쿠키가 함께 오는지(Q7), 개발 서버 HTTPS 여부(`test_token` Secure)

## 2. 결정 요인 (Decision Drivers)

- 보안: 신원이 모호하면 고르지 않고 거절 (CLAUDE.md 3절 fail closed)
- 기존 시스템 호환성: Bearer 우선 선례
- 일정: 1/8 범위에서 단순한 규칙

## 3. 대안 (Alternatives)

### A. 둘 다 오면 거절 (선택)
- 장점: 가장 단순, 신원 혼합 없음, 실패 시 닫힘
- 단점: 만료된 쿠키가 남은 브라우저 사용자는 막힘 (HttpOnly라 화면 JS로 지울 수 없음)

### B. common 우선
- 장점: 사용자 조회 불필요
- 단점: 다른 사용자 쿠키가 섞여도 조용히 한쪽 선택, 만료된 common이 유효한 auth를 막음

### C. auth 우선
- 장점: SSO(은행 공식 경로) 쪽
- 단점: 항상 사용자 조회, 1/8 테스트(common)과 맞지 않음

### D. 둘 다 검증 후 일치할 때만
- 장점: 남은 만료 쿠키에 강함, 신원 혼합 방지
- 단점: 규칙·테스트 수 많음, 1/8에는 과함

## 4. 결정 (Decision)

- 적용 범위: 일반 업무 경로. 관리 경로(`/admin/**`·`/api/**`)는 ADR-010 4절 "관리 경로 자격 증명 판정 순서"를 먼저 적용하고, 아래 2번(두 쿠키 → 401)은 관리 경로에 적용하지 않음 (관리 경로의 업무 쿠키만 → 403 `1002`) (2026-12-15 사용자 결정)
- 검증 순서
  1. `Authorization: Bearer`가 있으면 그 토큰만 검증하고 쿠키는 보지 않음 → Bearer 검증 실패 = 401 `1001`, 쿠키로 다시 시도하지 않음
     - `Authorization` 헤더가 있으나 `Bearer `가 아닌 형식·`Bearer ` 뒤가 빈 값·빈 헤더 → 401 `1001`, 쿠키로 내려가지 않음 (2026-12-15 사용자 결정). Bearer 외 인증 방식은 받지 않음
     - common 필터 선례(1절: Bearer가 아닌 `Authorization`은 무시하고 쿠키로 감)와 다름 → 잘못된 `Authorization`을 섞어 자격 증명 순서를 바꾸는 우회를 막기 위함 (fail closed, CLAUDE.md 3절)
  2. Bearer가 없고 `test_token`·`jwt_token`이 함께 오면 → 401 `1001`, 하위 호출 없음, 접근 로그에는 사유 코드만 (토큰 값 없음)
  3. 하나만 오면 → 그 쿠키 이름의 발급처 검증 규칙 적용 (쿠키 이름과 토큰 형식이 안 맞으면 거절, AUTH-007)
- 게이트웨이 관리 쿠키는 전달 경로 인증에 쓰지 않음 (ADR-010). 관리 쿠키만으로 전달 경로 호출 → 401 `1001`
- 하위 서비스로 보낼 때 `Authorization`·`test_token`·`jwt_token`·관리 쿠키를 지움
- 적용 범위: 2027-01-08까지 (재검토 조건 7절)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 신원 혼합 없음, 규칙이 한 문장
- common 기존 동작(Bearer 우선)과 같음
- `Authorization`이 있으면 결과가 그 헤더 하나로 정해짐 → 잘못된 헤더로 쿠키 경로를 끌어낼 수 없음

### 감수할 것 (Negative)
- 두 쿠키가 남은 브라우저는 다시 로그인하거나 쿠키를 지워야 함 (1/8 테스트 클라이언트는 영향 없음)
- Bearer가 아닌 `Authorization`을 붙여 보내는 클라이언트는 유효한 쿠키가 있어도 거절됨 (common 직접 호출 때는 통과하던 요청)

### 남은 위험 (Risks)
- 화면 요청을 게이트웨이로 보내는 단계(1/8 이후 A·B·C 결정)에서 공존이 실제로 생기면 사용자 불편 → D로 재검토
- 해결됨 (2026-12-15 사용자 결정, 4절 1번): ~~미결: `Authorization`이 있으나 Bearer가 아니거나 `Bearer ` 뒤가 빈 경우 — 거절할지 쿠키로 내려갈지 (common 선례는 쿠키로 내려감, 1절). 교차 검토 제안 = 거절~~ → 401 `1001`, 쿠키로 내려가지 않음
- 해결됨 (2026-12-22 사용자 결정, P3-1 D5): ~~미결: 같은 이름 쿠키(`test_token`·`jwt_token`) 또는 `Authorization`이 중복으로 올 때 처리 (교차 검토 제안 = 모호성으로 거절)~~ → 401 `1001` (어느 값을 믿을지 애매하면 거절)
- 해결됨 (2026-12-15 사용자 결정, 4절 적용 범위·ADR-010 4절): ~~미결: 관리 경로(`/admin/**`·`/api/**`)에서 ADR-010의 "관리 쿠키 또는 common Bearer" 규칙이 이 일반 순서보다 먼저 적용되는지, Bearer 없이 `test_token`·`jwt_token`이 함께 올 때 이 ADR(401 `1001`)과 ADR-010(업무 쿠키 → 403 `1002`) 중 어느 쪽인지. 교차 검토 제안 = 관리 경로는 ADR-010 먼저~~ → 관리 경로는 ADR-010 먼저, 업무 쿠키만 → 403 `1002`

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| AUTH-010a | 유효한 Bearer + 쿠키 둘 | Bearer로 인증, 쿠키 무시 | 통과 (로컬 12/22, 248건 / 실패 0) (common Bearer, P3-1) |
| (미부여) | 검증 실패 Bearer + 유효한 쿠키 하나 | 401 `1001`, 쿠키로 재시도 없음 | 통과 (로컬 12/22, 248건 / 실패 0) |
| (미부여) | `Authorization: Basic …`(Bearer 아님) + 유효한 쿠키 하나 | 401 `1001`, 쿠키로 재시도 없음, 하위 호출 0건 | 통과 (로컬 12/22, 248건 / 실패 0) |
| (미부여) | `Authorization: Bearer `(빈 값) + 유효한 쿠키 하나 | 401 `1001`, 쿠키로 재시도 없음 | 통과 (로컬 12/22, 248건 / 실패 0) |
| (미부여) | 빈 `Authorization` 헤더 + 유효한 쿠키 하나 | 401 `1001`, 쿠키로 재시도 없음 | 통과 (로컬 12/22, 248건 / 실패 0) |
| (미부여) | 관리 경로에 Bearer 없이 `test_token`·`jwt_token` 함께 | 이 ADR의 401이 아니라 ADR-010 판정 순서대로 403 `1002` (ADR-010 검증표) | 미확인 |
| AUTH-010b | Bearer 없이 `test_token`·`jwt_token` 함께 | 401 `1001`, 하위 호출 0건, 로그에 토큰 없음 | 통과 (로컬 12/22, 248건 / 실패 0) |
| AUTH-010c | 쿠키 하나만 | 해당 발급처 규칙 적용 | 통과 (로컬 12/23): `test_token` = common 규칙, `jwt_token` = auth 규칙 (HS256·`iss` 필수, ADR-030·031). auth는 사번 조회(P3-3) 전까지 검증을 통과해도 401이라 통과 경로는 DomainService 단위 테스트로 확인. `jwt_token` 중복·빈 값·이름 모를 쿠키만 → 401 |
| AUTH-010d | 관리 쿠키만으로 전달 경로 호출 | 401 `1001` | 미확인 (관리 쿠키 이름 미결 → P4-9). 이름 모를 쿠키만 오면 401은 통과 (로컬 12/23) |
| (미부여) | 중복 `Authorization`·같은 이름 쿠키 (12/22 보완) | 401 `1001` | 통과 (로컬 12/22, 248건 / 실패 0) |
| AUTH-010e | 하위 요청 헤더 | `Authorization`·두 쿠키·관리 쿠키 없음 | `Authorization`·두 쿠키 제거 통과 (로컬 12/22, 특이한 구분자 포함). 관리 쿠키는 이름이 정해지는 작업에서 확인 |

## 7. 다시 검토할 조건

- Q7 관찰 결과 실제 공존이 확인됨
- 화면 요청 신원 확인 방식 결정 (1/8 이후, 브라우저 JWT 경로가 생길 때)
- 운영 발급처 구성이 개발 서버와 다름

## 8. 참고 (References)

- `common/…/infrastructure/config/JwtAuthenticationFilter.java`, `common/…/infrastructure/security/JwtProvider.java`
- `common/…/adapter/web/UserController.java`, `auth/…/adapter/web/UserController.java`·`WooriSSOController.java`·`SSOController.java`
- architect 조사 (2026-12-14, #5 노션 일지 2절)
