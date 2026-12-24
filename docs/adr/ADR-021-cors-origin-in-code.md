# ADR-021 CORS 허용 origin — starter처럼 코드에 `*`

| 항목 | 내용 |
|---|---|
| 상태 | 대체됨 (ADR-038) |
| 결정일 | 2026-12-16 |
| 결정자 | 사용자 (선택지 A) |
| 관련 | P2-2, ADR-016 (4절 origin 줄 대체), PAT-006, open-questions Q16 |

## 1. 배경 (Context)

- ADR-016은 허용 origin 패턴을 설정 `gateway.cors.allowed-origin-patterns`에 두고, 값이 없거나 비면 기동 실패하게 함
- 확인됨(소스): starter `WebMvcAutoConfiguration.java` 35~41행은 `allowedOriginPatterns("*")`를 코드에 바로 적음. 다른 모듈에는 CORS 설정이 없음
- 설정 파일도 jar 안에 들어가 값을 바꾸려면 커밋·재배포가 필요함 → 설정에 두는 장점이 작음

## 2. 결정 요인 (Decision Drivers)

- 팀 코드와 같은 모양
- 게이트웨이 전용 설정·검사 줄이기

## 3. 대안 (Alternatives)

### A. starter처럼 코드에 `*` (선택)
- 장점: starter와 같음. properties 4개 파일의 같은 줄과 빈 값 검사가 없어짐
- 단점: 허용 목록으로 좁힐 때(Q16) 코드를 고침

### B. 설정에 둠 (ADR-016 유지)
- 장점: 값 변경이 설정 한 줄
- 단점: 팀 코드와 다름. 값 변경에도 결국 재배포가 필요함

## 4. 결정 (Decision)

- A 채택. `CorsConfig`가 starter와 같은 값(`/**`, origin 패턴 `*`, GET·POST, 모든 헤더, credentials)을 코드에 둠
- `gateway.cors.allowed-origin-patterns` 설정과 빈 값 검사를 없앰
- 하위 CORS 헤더 중복 제거(`DedupeResponseHeader`)는 ADR-016 그대로
- ADR-016 4절 "허용 origin 패턴 = 설정 `gateway.cors.allowed-origin-patterns` … 코드에 기본값을 두지 않음"은 이 ADR로 대체됨

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- CORS 값의 기준이 starter 한 곳과 같은 모양

### 감수할 것 (Negative)
- Q16에서 허용 목록을 정하면 코드 수정·재배포

### 남은 위험 (Risks)
- 모든 origin + credentials 허용 위험은 그대로 (Q16 미결)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| SKEL-007 | 사전 요청·하위 CORS 헤더 중복·오류 응답 CORS | ADR-016과 같음 | 통과 (`CorsTest` 7건, 로컬 12/16). properties 4개 파일에 설정 줄 없음 (grep) |

## 7. 다시 검토할 조건

- Q16에서 허용 origin 목록을 정할 때

## 8. 참고 (References)

- starter `autoconfigure/WebMvcAutoConfiguration.java` 35~41행
