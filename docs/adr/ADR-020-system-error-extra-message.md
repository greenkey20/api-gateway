# ADR-020 처리하지 못한 예외(`9999`)의 `extraMessage` — starter와 같게 예외 원문

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-16 |
| 결정자 | 사용자 (선택지 B) |
| 관련 | P2-2, ADR-014 (4절 `9999` `extraMessage` 줄 대체), ADR-019, PAT-002 |

## 1. 배경 (Context)

- ADR-014는 게이트웨이 `9999`의 `extraMessage`에 예외 문구를 넣지 않기로 함 (내부 정보 노출 방지, 원인은 `trace_id`로 로그에서 찾음)
- 확인됨(소스): starter `RestErrorHandler.java` 58~68행은 처리하지 못한 예외를 `9999`로 내고 `extraMessage = ex.getMessage()` → 기존 MSA는 지금도 오류 원문(SQL 문구 등)을 응답에 내보냄
- 사용자 판단 (12/16): 게이트웨이가 없는 지금도 모든 오류가 노출되고 있으므로, 게이트웨이를 만들면서 정보 범위를 줄일 필요가 없음
- ADR-019 뒤 `DomainException`은 이미 starter와 같게 예외 문구를 내보냄 → `9999`만 다르게 남아 있었음

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성: 화면·개발자가 받는 오류 정보가 기존 MSA와 같음
- 디버깅: `trace_id` 작업(P3-5) 전에도 응답만으로 원인을 볼 수 있음
- 보안: 게이트웨이 자체 오류 원문에 내부 정보가 섞일 수 있음 (기존 MSA와 같은 수준으로 받아들임)

## 3. 대안 (Alternatives)

### A. 비워 둠 (ADR-014 유지)
- 장점: 게이트웨이 자체 오류의 내부 문구가 바깥에 나가지 않음
- 단점: 기존 MSA와 다름. 원인을 보려면 서버 로그를 찾아야 함

### B. starter와 같게 예외 원문 (선택)
- 장점: 기존 MSA와 같음. `DomainException`과 처리하지 못한 예외의 규칙이 하나가 됨 (ADR-019 R-1 위험이 사라짐)
- 단점: 게이트웨이 자체 오류 원문(하위 연결 오류 문구 등)이 응답에 나감

## 4. 결정 (Decision)

- B 채택
- 5xx `ResponseStatusException`·그 밖 예외 → 500·`9999`, `extraMessage = ex.getMessage()` (starter `RestErrorHandler` 58~68행과 같음)
- ERROR 로그(메서드·경로 + 예외)는 그대로. 로그에 토큰·요청 본문을 넣지 않는 규칙(CLAUDE.md 3절)은 그대로
- ADR-014 4절 "`9999`의 `extraMessage`에는 예외 문구를 넣지 않음"은 이 ADR로 대체됨

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 오류 응답 규칙이 starter와 완전히 같아짐 (`DomainException`·처리하지 못한 예외 모두 예외 문구)

### 감수할 것 (Negative)
- 게이트웨이 자체 오류 원문이 응답에 나감 (기존 MSA와 같은 수준)

### 남은 위험 (Risks)
- 운영 적용 전 보안 검토에서 다시 볼 수 있음 (오류 원문 노출 범위)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR20-001 | 처리하지 못한 예외 | 500, `9999`, `extraMessage` = 예외 문구 | 통과 (`GatewayErrorResponseTest` `내부_오류_9999`, 로컬 12/16) |
| ADR20-002 | 5xx `ResponseStatusException` | 500, `9999`, `extraMessage` = 예외 문구 | 통과 (`서버_상태_예외_9999`, 로컬 12/16). 전체 `gradlew.bat --offline build` 119건 실패 0 |

## 7. 다시 검토할 조건

- 운영 적용 전 보안 검토, 또는 기존 MSA가 오류 원문 노출 정책을 바꿀 때

## 8. 참고 (References)

- starter `exception/RestErrorHandler.java` 58~68행
