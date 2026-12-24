# P3-5 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | P3-5 (추적 ID, 접근 로그) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4` (모델 `gpt-6-luna`), `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-24 |
| 호출 | Claude Code 메인 세션 (사용자 확인) |
| 입력 | 승인된 요구(P3-5 완료 조건), 결정(ADR-005, 006, 019, 022), 실제 변경(커밋 전 `src`, 새 파일 포함), 테스트 결과(520건, 실패 0) |
| 읽지 않게 한 것 | 키가 든 프로필 설정 파일, `build/`, `bin/`, `CLAUDE.local.md`, 이전 검토 기록. 실행 기록의 명령에 이 파일을 연 것은 없음. 검토 전후 작업 파일의 변경도 없음 |
| 이전 검토 | Claude Code 하위 agent `reviewer` 2회 (모두 APPROVE WITH COMMENTS) |

## 1. Codex 검토 원문

### 판정
APPROVE WITH COMMENTS — 추적·접근 로그의 주요 경로는 요구에 맞지만, common 로그인 거절은 인증 실패 사유를 기록하지 않습니다.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| R1 | Medium | `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/proxy/CommonClientImpl.java:105-107` | common 로그인 요청이 400·오류 코드 `0002`로 거절됨 | 이 경로는 사유 코드가 없는 `DomainException`을 던집니다. 전역 처리기와 접근 로그는 원인 예외에서 사유를 읽으므로, 해당 요청의 로그에는 `reason=-`가 기록됩니다. 테스트도 이 결과를 기대합니다 (`AccessLogTest.java:517-523`). 인증 실패 사유를 포함하라는 LOG-001 조건을 로그인 거절에도 적용한다면 완료 조건을 충족하지 못합니다. | common 로그인 거절에 제한된 내부 사유 코드를 전달하고, 같은 응답 형식과 오류 코드를 유지하는 테스트를 추가하세요. |

### 확인했지만 문제 없던 것
- `trace_id`는 외부 값을 제거하고 게이트웨이 UUID 하나로 요청 헤더와 응답 헤더에 설정합니다. common 로그인 호출에도 Reactor Context의 값을 전달합니다.
- 접근 로그는 요청 경로만 기록하고 쿼리·헤더·쿠키·본문 값은 기록하지 않습니다. 인증 실패 사유는 정해진 코드로 제한되며 응답 본문에는 포함되지 않습니다.
- `/metrics` 경로의 2xx 응답은 제외하고, 로그 중복 방지를 `AtomicBoolean`으로 처리합니다.
- 제공된 테스트 결과는 변경된 최종 소스 기준 Windows 오프라인 빌드와 520건 통과로 보고되었습니다. 이 리뷰에서는 테스트를 실행하지 않았습니다.

### 확인하지 못한 것
- 개발 서버와 Loki 연동은 확인하지 못했습니다.
- Linux 연결 끊김 신호와 응답 중 `AbortedException` 분기는 제공된 설명대로 미검증입니다.

## 2. 지적 처리

| ID | 처리 | 근거 |
|---|---|---|
| R1 | 기각 | 사실은 맞음: common이 로그인을 거절하면 `reason`이 `-`로 남음. 그러나 common은 없는 사번, 비밀번호 오류, 횟수 초과, 사용 정지를 모두 `0002` 하나로 돌려줌 (`CommonClientImpl` 주석) → 코드를 붙여도 "로그인 거절" 이상은 알 수 없음. 로그인 경로의 `1001`은 common 거절뿐이라(common 토큰 확인 실패는 `1005`) `uri`와 `errorCode`로 이미 구분됨. ADR-022의 LOG-001 기대 결과는 상태와 오류 코드이고, `reason`은 게이트웨이의 토큰 검증 실패용임. `guide/authentication.md` 4절에 이 동작을 적어 둠 |

- 코드 변경 없음 → 재검토와 재테스트 없음
