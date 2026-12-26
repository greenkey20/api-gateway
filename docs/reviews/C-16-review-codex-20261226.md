# C-16 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | C-16 (기존 코드 참고 기준 다시 정하기) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4` (모델 `gpt-6-luna`), `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-26 |
| 호출 | Claude Code 메인 세션 (사용자 확인) |
| 입력 | 승인된 요구, 결정(ADR-018, 014, 039), "기존과 다른 점" 표, 실제 변경(커밋 전 `src`, 새 파일 포함), 테스트 결과(963건, 실패 0, 건너뜀 3) |
| 읽지 않게 한 것 | 키가 든 프로필 설정 파일, `CLAUDE.local.md`, `docs/verification/`, `docs/reviews/`. 이 파일들이 없는 사본에서 실행함. 검토 전후 사본의 변경 없음 |
| 이전 검토 | Claude Code 하위 agent `reviewer` (차이 목록을 받은 뒤 판정 3번: `REQUEST CHANGES`, `REQUEST CHANGES`, `APPROVE WITH COMMENTS`) |

## 1. Codex 검토 원문

### 판정
REQUEST CHANGES — 종료 시 재시도 구독은 취소되지만, 진행 중인 실제 라우트 적재는 계속될 수 있습니다.

### 지적

| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| R1 | Medium | `src/main/java/com/tradegene/api_gateway/commandservice/application/service/RouteService.java:45` | DB 조회나 라우트 교체가 진행 중일 때 애플리케이션을 종료 | `reload()`가 실제 적재 체인을 내부에서 별도로 `subscribe()`합니다. 호출자가 받은 `result.asMono()`를 취소해도 이 내부 구독은 취소되지 않아, 종료 뒤에도 적재 또는 라우트 교체가 이어질 수 있습니다. `RouteLoadRunner.destroy()`가 취소하는 것은 바깥 구독뿐입니다. | 종료 신호가 내부 적재에도 전달되도록 조정하고, 진행 중 적재가 취소되거나 종료 전에 정리되는지 실제 `RouteService`와 연결한 테스트로 확인하세요. |

### 확인했지만 문제 없던 것

- 인증 처리에서 Bearer 알고리즘 선택은 서명 검증 전에 경로 선택에만 쓰이고, 발급처별 `JwtParser`가 알고리즘을 다시 제한합니다. 알 수 없는 출처도 인증 실패로 닫힙니다.
- JWT 설정은 비밀을 `Environment`로 읽고, 누락·빈 값·HMAC 최소 길이 미달을 거절합니다. 설정 오류 문구는 속성 이름과 길이만 사용합니다.
- `MapperUtil.copyProperties`는 기본 생성자 실패 시 `null`, 복사 오류 시 지금까지 생성된 객체를 반환하는 동작을 테스트가 확인합니다. 정한 대체 동작과 일치합니다.
- 제공된 실행 결과(963건, 실패 0, 건너뜀 3)는 검토 입력으로만 확인했습니다. 제가 테스트를 실행하지는 않았습니다.

### 확인하지 못한 것

- 요청문에서 지정한 `docs/reviews/README.md`가 저장소에 없어 출력 형식의 별도 세부 규칙은 대조하지 못했습니다.
- 테스트 실행은 요청된 읽기 전용 검토 범위에 따라 하지 않았습니다.

## 2. 지적 처리

| ID | 처리 | 근거 |
|---|---|---|
| R1 | 기각 | 이번 변경으로 생긴 것이 아님. 부른 쪽이 취소해도 적재를 끝까지 하는 것은 ADR-039 4절에서 정한 동작임 (중간에 끊으면 다음 적재와 겹칠 수 있음). 종료할 때 남는 일은 10초로 제한된 DB 조회 1번과 메모리 목록 교체뿐이고, 5초마다 다시 하는 것은 `RouteLoadRunner.destroy()`가 멈춤 |
