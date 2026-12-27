# P4-3 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | P4-3 (라우트 목록 조회), 커밋 33d6a73 (관리 API의 작성 모양 변경) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4` (모델 `gpt-6-luna`), `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-28 |
| 호출 | Claude Code 메인 세션 (사용자 확인) |
| 입력 | 승인된 요구(REG-006), 결정(ADR-002, 010, 018, 019), 실제 변경(커밋 전 `src`와 33d6a73의 `src`), 테스트 결과(1208건, 실패 0, 건너뜀 1) |
| 읽지 않게 한 것 | 키가 든 프로필 설정 파일, `CLAUDE.local.md`, `docs/verification/` (요청문으로 금지함). 실행 기록에 연 흔적이 없고, 검토 전후 작업 폴더의 변경 없음 |
| 이전 검토 | Claude Code 하위 agent `reviewer`: P4-3은 `REQUEST CHANGES` 뒤 `APPROVE`, 33d6a73은 `APPROVE` |

대상 A = P4-3, B = 33d6a73

## 1. Codex 검토 원문

### 판정
A: **APPROVE WITH COMMENTS** — 조회 조건, 오름차순 keyset, 취소 행 제외와 `has_next` 계산은 요구에 맞지만 양수 `page_size` 상한이 없습니다.  
B: **APPROVE** — 검증과 저장 흐름을 대조한 결과 동작 변화가 보이지 않습니다.

### 지적

| ID | 대상(A/B) | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|---|
| A-1 | A | Low | `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/database/ApiQueryReaderImpl.java:32-49` | 인증된 관리 요청에서 큰 양수 `page_size`를 반복 요청 | 입력값 그대로 조회 한도와 `collectList()` 크기로 사용합니다. 큰 값을 주면 DB 조회와 메모리 사용량이 커질 수 있고, `Integer.MAX_VALUE`에서는 `pageSize + 1` 정수 오버플로도 발생합니다. | 적절한 최대 크기를 정해 검증하고, API 규격과 테스트에 반영하는 것을 권고합니다. |

### 확인했지만 문제 없던 것
- A는 `api_id` 오름차순 정렬과 `api_id > last_api_id` 조건을 사용하고, `page_size + 1` 조회로 `has_next`를 판정합니다. `cancel_yn = N` 조건도 적용합니다.
- A의 `%`, `_`, 역슬래시 이스케이프와 정확 일치 `http_method` 처리는 코드와 제공된 테스트 사례가 서로 맞습니다.
- A의 조회 경로는 R2DBC와 Reactor를 사용하며 동기 DB 호출이나 `block()` 사용은 확인되지 않았습니다. 20초 timeout도 조회 Mono 바깥에 설정돼 있습니다.
- B의 등록·수정·취소 검증, 저장 대상 설정, 출력 변환을 변경 전후로 대조했습니다. 취소 상태 확인과 마지막 활성 API 취소 방지 조건도 유지됩니다.

### 확인하지 못한 것
- 제공된 빌드·테스트 결과는 입력으로 확인했으며, 이 리뷰에서 테스트를 다시 실행하지 않았습니다.
- 개발 서버 동작은 제공된 설명대로 미검증입니다.

## 2. 지적 처리

| ID | 처리 | 근거 |
|---|---|---|
| A-1 | 기각 (코드), 규격에 한 줄 더함 | 하나은행 Role scroll에도 상한이 없고 `page_size + 1`도 같음 (`RoleQueryReaderImpl`). WebFlux 때문이 아닌 차이는 만들지 않기로 함. 승인된 계획의 "남은 위험"에 적힌 항목이고, 관리자만 부르며 라우트 수가 적음. 상한이 없다는 것을 `guide/api.md`에 적음 |
