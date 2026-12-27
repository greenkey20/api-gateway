# ADR-005 신원 헤더 교체 범위 — `user_id`·`employee_number`만

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | ~2026-12-10 (노션 작업 일지 "결정 기록"). 2026-12-11 사후 기록 |
| 결정자 | 사용자 |
| 관련 | 모듈 `CLAUDE.md` 3절, 노션 설계 문서 "설계 근거 1", ai-context PAT-004, AUTH-009·019 |

## 1. 배경 (Context)

- 하위 서비스는 요청 헤더 `user_id`·`entity_id`·`portfolio_id`·`employee_number`를 작업 문맥에 넣고, 그 값이 하위 호출·메시지·업무 기록으로 이어짐 (PAT-004·005)
- 지금 구조에서는 이 값의 신뢰 경계가 없음 → 게이트웨이가 신뢰 경계를 다시 정함
- 화면은 작업 대상(조직·포트폴리오)을 상황에 따라 바꿔 보냄 (포트폴리오 개요 진입 시 0, 포트폴리오 선택 시 그 값)

## 2. 결정 요인 (Decision Drivers)

- 보안: 누가 한 작업인지(신원) 기록이 믿을 수 있어야 함
- 기존 시스템 호환성: 헤더 이름·형식 유지, 화면 동작 유지
- 성능: 요청마다 추가 조회를 늘리지 않음
- 책임 분리: 업무 데이터 소유 확인은 업무 규칙을 아는 서비스

## 3. 대안 (Alternatives)

### A. 신원 헤더 4개 모두 교체

- 장점: 외부 값이 하나도 남지 않음
- 단점: 조직·포트폴리오는 토큰에 없음 → 요청마다 조회 필요(지연·장애 전파). 화면이 바꾸는 값을 고정값으로 덮어 화면 동작이 달라짐

### B. 값이 없을 때만 채움

- 장점: 구현 단순
- 단점: 외부에서 넣은 값이 그대로 통과 → 신뢰 경계가 생기지 않음

### C. `user_id`·`employee_number`만 항상 덮어씀 (선택)

- 장점: 신원(누구인지)은 토큰 값만 남음, 화면 동작 유지, 추가 조회 없음(common 토큰)
- 단점: 조직·포트폴리오 단위 권한은 게이트웨이가 보장하지 않음

## 4. 결정 (Decision)

- 들어온 `user_id`·`employee_number`를 항상 지우고 검증한 토큰 값으로 다시 채움
  - `user_id` ← common `userId` / auth `sub`
  - `employee_number` ← common `sub` / auth 사용자 조회 결과
- `entity_id`·`portfolio_id`는 바꾸지 않고 그대로 전달 (작업 대상 값)
- `trace_id`도 같은 방식으로 항상 덮어씀 (노션 결정 기록 12/11)
- 하위로 보낼 요청의 `Connection`은 `Upgrade`만 남기고 비움
  - Spring Cloud Gateway가 `Connection`에 적힌 이름의 헤더를 지우므로, 그대로 두면 넣어 준 신원 헤더와 `trace_id`가 빠질 수 있음
  - 뺄 이름을 골라내지 않음. 따옴표가 든 값처럼 라이브러리가 다르게 읽는 모양을 놓칠 수 있음
  - `Upgrade`는 웹소켓 연결에 필요함
- API 권한은 업무 데이터 소유 확인을 대신하지 않음

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 하위 기록의 "누가"가 검증된 값이 됨, 서비스 코드 변경 없음
- 요청당 추가 조회 없음 (auth 토큰만 사번 조회 + 캐시)

### 감수할 것 (Negative)

- 클라이언트가 `Connection`에 이름을 적은 다른 헤더도 하위로 감 (HTTP 규칙은 중간 서버가 지우라고 함). `Connection` 없이도 보낼 수 있는 헤더라 새 위험은 없음
- 조직·포트폴리오 단위 접근 통제는 서비스 책임으로 남음

### 남은 위험 (Risks)

- 서비스가 조직·포트폴리오 소유를 실제로 검사하는지 미확인 → 운영 적용 검토 항목 (open-questions Q6)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| AUTH-009 | 외부 `user_id`·`employee_number` 헤더 | 지우고 검증 값으로 채움 | 통과 (로컬 12/22, #10 P3-1로 옮겨 확인: 대소문자 변형·중복 포함 `CommonJwtAuthenticationTest` AUTH-009) |
| AUTH-019 | `entity_id`·`portfolio_id` | 그대로 전달 | 통과 (로컬 12/22, #10 P3-1 `CommonJwtAuthenticationTest` AUTH-019) |
| TRACE-001 | 외부 `trace_id` | 게이트웨이 UUID로 덮어씀 | 통과 (로컬 12/24, 대소문자 변형과 중복 포함 `TraceIdTest`) |
| AUTH-009, AUTH-019, TRACE-001 | `Connection`에 다른 값이 적힌 요청 (HTTP, 웹소켓) | 신원 헤더, 작업 대상 헤더, `trace_id`가 모두 하위로 감 | 통과 (로컬 12/26 `CommonJwtAuthenticationTest`, `WebSocketRouteTest`) |

- 신원 헤더 위조 테스트는 공용 개발 서버에서 하지 않음 (로컬 테스트만)

## 7. 다시 검토할 조건

- 운영 적용 때 조직·포트폴리오 권한을 게이트웨이에서 맡기로 할 때
- auth 토큰에 사번·역할 클레임이 추가될 때 (조회 제거)

## 8. 참고 (References)

- 노션 설계 문서 "설계 근거 1"
- 토스 SLASH23 (Sanitize·Passport)
- ai-context `http-trace.md`, PAT-004·005
