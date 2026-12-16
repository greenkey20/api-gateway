# ADR-017 프레임워크가 거절한 클라이언트 요청 — 원래 4xx 상태 유지 + 게이트웨이 코드 `1009`

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-16 |
| 결정자 | 사용자 (선택지 B) |
| 관련 | 이슈 #7 (P2-2, reviewer 지적 M-1), ADR-014, PAT-002 |

## 1. 배경 (Context)

- P2-2 첫 구현은 404가 아닌 모든 예외를 500·`9999`(게이트웨이 내부 오류) + ERROR 스택 로그로 응답함
- WebFlux는 클라이언트 잘못을 `ResponseStatusException` 하위 예외로 던짐: 405 `MethodNotAllowedException`, 406 `NotAcceptableStatusException`, 415 `UnsupportedMediaTypeStatusException`, 400 `ServerWebInputException`
- 그 결과 클라이언트 잘못이 "게이트웨이 내부 오류"로 보이고, 인증 없이 반복 요청만으로 ERROR 로그를 쌓을 수 있었음 (reviewer 지적 M-1)
- ADR-014 코드 표에는 405·406·415 같은 상황에 맞는 코드가 없음

## 2. 결정 요인 (Decision Drivers)

- 운영: ERROR 로그는 게이트웨이 내부 문제에만 남겨야 함 → 경보 오탐·Loki 오염 방지
- 호환성: HTTP 상태는 원래 의미(405·415 등)를 유지함
- 보안: 프레임워크 사유 문구를 응답에 내보내지 않음

## 3. 대안 (Alternatives)

### A. 원래 상태 + `0003`(입력값 오류) 재사용
- 장점: 기존 MSA도 입력 해석 실패를 `0003`으로 냄. 코드 수가 늘지 않음
- 단점: ADR-014의 `0003` 뜻(관리 API 입력값 오류)을 넓혀야 함. 405·406은 "입력값" 오류가 아님

### B. 원래 상태 + 게이트웨이 전용 새 코드 `1009` (선택)
- 장점: 뜻이 분명함. ADR-014의 기존 코드 뜻을 바꾸지 않음
- 단점: 한 코드가 여러 HTTP 상태(400·405·406·415 등)로 나감

### C. 500·`9999` 유지, 4xx일 때만 ERROR 로그를 남기지 않음
- 장점: 변경이 가장 작음
- 단점: 클라이언트 잘못이 계속 500으로 보임

## 4. 결정 (Decision)

- 새 코드 `1009` "요청을 처리할 수 없습니다." — 게이트웨이(프레임워크)가 요청 형식·메서드 때문에 거절한 경우
- 응답 HTTP 상태 = 예외의 원래 4xx 상태 (코드 표의 HTTP 칸은 "4xx (원래 상태)")
- 매핑 순서: 게이트웨이 예외 → 해당 코드 / 404 → `1003` / 그 밖 4xx → `1009` / 5xx·그 밖 예외 → 500·`9999`
- ~~`1009`의 `extraMessage` = null~~ → 대체됨 (ADR-019, 12/16): `1009` 오류 문구 (`DomainException(ERROR_1009)`과 같음). 프레임워크 사유 문구는 여전히 넣지 않음
- 로그: `1009`는 WARN 한 줄(메서드·경로·상태)만, 스택 없음. `9999`만 ERROR + 스택
- 관리 API의 칸 검증 오류는 지금처럼 `0001`·`0003` (ADR-014). `1009`는 칸 검증 이전에 프레임워크가 거절한 경우에만 씀

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 클라이언트 잘못과 게이트웨이 내부 오류가 응답 코드와 로그 레벨로 나뉨

### 감수할 것 (Negative)
- 한 코드가 여러 HTTP 상태로 나감 → 화면·운영자는 HTTP 상태로 세부 원인을 봄
- 관리 API 본문 해석 실패(400 `ServerWebInputException`)는 starter MSA와 달리 `0003`이 아닌 `1009`가 될 수 있음 → P4-2 관리 API 구현 때 칸 검증 오류와 나누는 기준을 다시 확인

### 남은 위험 (Risks)
- 5xx `ResponseStatusException`(예: 하위 응답 시간 초과 504)은 아직 `9999` → 1005·1006 매핑 작업에서 처리

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ERR-4XX | 405·415 등 프레임워크 거절 | 원래 상태, `errorCode` = `1009`, `extraMessage` null, 사유 문구 없음 | 통과 (405·415·400, `GatewayErrorResponseTest`·`CorsTest`, 로컬 12/16). 수정 전에는 500으로 나와 실패함. 406은 테스트 안 함 |
| ERR-500 | 게이트웨이 내부 예외 | 500, `9999`, ~~예외 문구 없음~~ (ADR-020으로 예외 문구) | 통과 (`GatewayErrorResponseTest`, 로컬 12/16) |

## 7. 다시 검토할 조건

- P4-2 관리 API에서 본문 해석 실패를 `0003`으로 볼지 정할 때
- 화면이 `errorCode`로 분기하기 시작할 때 (지금은 분기하지 않음, ADR-014 1절)

## 8. 참고 (References)

- 코드: `exception/GatewayErrorWebExceptionHandler.java`, `exception/ErrorInfo.java` (ADR-018·019로 이름·위치 바뀜)
- 테스트: `GatewayErrorResponseTest`
- Spring Framework 문서 "WebFlux — Exceptions" (`ResponseStatusException` 하위 예외)
