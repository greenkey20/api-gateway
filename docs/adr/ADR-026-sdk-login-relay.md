# ADR-026 Python SDK 로그인 중계 — common 로그인 경로를 그대로 전달 (제안)

| 항목 | 내용 |
|---|---|
| 상태 | 기각 (2026-12-23 사용자 결정: 게이트웨이가 토큰을 발행함, ADR-033) |
| 결정일 | — (Python SDK 담당자 답변 + 사용자 결정 전) |
| 결정자 | 사용자 |
| 관련 | P6-4 (Python SDK 연동 테스트), P3-1, P4-4, P4-7, L-4, ADR-007·ADR-008·ADR-011·ADR-024, open-questions Q26 |

## 1. 배경 (Context)

- Python SDK 파트가 게이트웨이를 거쳐 업무 API를 호출하는 연동 테스트를 희망함 (보고됨(12/18 사용자, 담당자 구두))
- 로그인 경로 후보 2가지
  - A: SDK가 common/auth 로그인을 직접 호출하고, 게이트웨이는 업무 API 토큰 검증만 함 → 기존 설계 그대로, 이 ADR 불필요
  - B: SDK가 common/auth에 직접 닿지 못함 → 게이트웨이가 로그인 요청을 중계함. 담당자 답변 전, 사용자 예상은 B (가정)
- B를 검토하며 확인한 사실
  - 우리은행 화면은 common 로그인 `POST /api/user/login`을 씀. auth 로그인은 KDB 전용 (확인됨(소스), `docs/ai-context/auth.md` 1.1)
  - common 로그인 응답 본문에는 토큰이 없음. 토큰은 `Set-Cookie: test_token`(HttpOnly·Secure·SameSite=None·Path `/`)으로만 옴 (확인됨(소스), auth.md 1.2·2절)
  - common 토큰 = HS512, 유효 1시간 (확인됨(소스), auth.md 2절) → 게이트웨이 검증은 P3-1 범위
  - common 로그인은 조회가 아님: 실패하면 실패 횟수를 저장하고 5회 이상이면 거부함 (확인됨(소스), auth.md 1.2)
  - `/api/**`는 게이트웨이 예약 경로라 `ReservedPathFilter`가 404 `1003`으로 막음 (확인됨(실행), ADR-024 `ReservedPathFilterTest`) → `/api/user/login`을 그 모양대로 열 수 없음
  - 하위 전달 경로의 접두어 규칙은 ADR-008 4절에서 미결
  - ADR-007: 1/8까지 기존 API는 조회만 연결

## 2. 결정 요인 (Decision Drivers)

- 보안: ID/PW가 게이트웨이를 지나감 → 기록 금지, 인증 생략 경로는 최소·명시. 반복 실패로 다른 사용자 계정이 잠길 수 있음
- 기존 시스템 호환성: 하위 응답 본문을 바꾸지 않음 (`CLAUDE.md` 4절), 기존 MSA 수정 없음
- 개발 일정: 동적 라우팅(P4-4) 전이라 설정 파일 정적 라우트로 열어야 함
- 운영 복잡성: 같은 접두어 규칙을 P4-4에서도 그대로 씀

## 3. 대안 (Alternatives)

### B1. common 로그인 경로를 그대로 중계 [추천]

- 외부 `POST /common/api/user/login` (접두어는 4절 ①) → 접두어 제거 → common `POST /api/user/login`
- 요청 본문·응답 본문·`Set-Cookie`를 바꾸지 않고 전달. SDK가 응답의 `test_token` 쿠키 값을 꺼내 이후 요청에 `Authorization: Bearer <토큰>`으로 보냄 (ADR-011 Bearer 우선과 맞음)
- 장점: 게이트웨이 코드는 라우트 1개 + 인증 생략 표시뿐, 하위 응답 그대로
- 단점: SDK가 쿠키에서 토큰을 꺼내는 처리를 해야 함 (`Secure` 쿠키라 HTTP로 받으면 HTTP 클라이언트가 자동으로 다시 보내지 않을 수 있음 → SDK가 직접 꺼내면 상관없음)

### B2. 게이트웨이 전용 로그인 API가 토큰을 응답 본문에 담아 줌

- 장점: SDK 쪽이 단순함 (본문에서 토큰을 읽음)
- 단점: 하위 응답을 바꾸는 셈 (4절 약속과 충돌), 게이트웨이가 토큰을 다루는 코드가 늘어남, 응답 형식을 새로 정해야 함

### B3. JWT 대신 외부 연동용 별도 인증 (L-4: API 키·mTLS) 앞당김

- 장점: 사람 ID/PW를 SDK가 다루지 않음, 외부 연동 정식 방식
- 단점: 1/8 범위 밖 설계·구현량, 키 발급·관리 절차가 필요함

## 4. 결정 (Decision)

- 미결. 담당자 답변이 B이면 B1을 추천함
- B1을 고를 때 함께 정할 것
  1. 하위 전달 경로 접두어 규칙: 서비스 이름 접두어(`/common/...`) + 전달 전 접두어 제거 [추천]. P4-4 동적 라우팅의 경로 모양도 이 규칙을 따름 (ADR-008 4절 미결 해소)
  2. ADR-007 예외 범위: common `POST /api/user/login` 1개 경로만, 개발 서버만
  3. 인증 생략 표시: 라우트 metadata로 명시한 경로만 JWT 검증을 건너뜀, 표시가 없으면 인증 필요 (fail closed). P3-1 JWT 필터 설계에 반영
- 지켜야 할 조건 (B1 채택 때)
  - 로그인 POST 자동 재시도 0회 (`CLAUDE.md` 7절)
  - 요청 본문(ID/PW)·응답 `Set-Cookie`·토큰을 로그에 남기지 않음 (`CLAUDE.md` 3절)
  - 하위 응답 본문·`Set-Cookie` 그대로 전달
  - 신원 헤더 교체 필터는 로그인 경로에서도 들어온 `user_id`·`employee_number`를 지움 (채울 신원이 없으므로 비운 채 전달)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- SDK 연동에 필요한 게이트웨이 인증은 P3-1(common)뿐 → P3-2·P3-3(auth)이 늦어도 연동 테스트 가능
- 접두어 규칙이 정해져 P4-4 라우팅 설계가 이어짐

### 감수할 것 (Negative)

- 1/8 전에 조회가 아닌 경로 1개를 연결함 (ADR-007 예외)
- SDK가 1시간마다 다시 로그인해야 함 (common 토큰 유효 1시간)

### 남은 위험 (Risks)

- 반복 실패로 계정 잠금: 게이트웨이를 통해 틀린 비밀번호가 5회 넘게 오면 해당 계정이 잠김 → 사용량 제한(P4-7) 전에는 개발 서버·SDK 테스트 담당자에게만 경로를 알림
- 개발 서버가 HTTP인지 HTTPS인지 모름 (Q26) → `Secure` 쿠키 처리 방식에 영향
- 담당자가 B3(별도 인증)를 원하면 이 ADR은 기각하고 L-4 일정을 다시 봄

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR26-001 | 토큰 없이 로그인 중계 경로 POST (목 서버) | 하위까지 전달, 응답 본문·`Set-Cookie` 그대로 | 미확인 |
| ADR26-002 | 토큰 없이 인증 생략 표시가 없는 다른 경로 | 401 | 미확인 |
| ADR26-003 | 로그인 중계 경로에서 하위가 5xx·시간 초과 | 재시도 0회 (하위 호출 1건) | 미확인 |
| ADR26-004 | 로그인 요청 처리 뒤 접근 로그 | 본문·쿠키·토큰 없음 | 통과 (로컬 12/24 `AccessLogTest`) |
| ADR26-005 | `/api/user/login` 직접 요청 | 404 `1003` 유지 (ADR-024) | 미확인 |
| ADR26-006 | 로그인 응답 쿠키의 토큰을 Bearer로 보내 업무 API 호출 (개발 서버, SDK) | 통과·신원 헤더 교체 | 서버 미확인 |

## 7. 다시 검토할 조건

- Python SDK 담당자 답변이 A이면 → 기각
- 별도 인증(L-4)을 1/8 전에 하기로 하면 → B3로 다시 검토
- 운영 적용 협의 때 (사람 계정 ID/PW를 외부 프로그램이 다루는 방식 자체를 다시 봄)

## 8. 참고 (References)

- `docs/ai-context/auth.md` 1.1·1.2·2절
- ADR-007·ADR-008·ADR-011·ADR-024
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/ReservedPathFilter.java`
