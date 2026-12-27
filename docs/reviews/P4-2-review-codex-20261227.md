# P4-2 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | P4-2 (라우트 등록, 수정, 취소 관리 API) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4` (모델 `gpt-6-luna`), `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-27 |
| 호출 | Claude Code 메인 세션 (사용자 확인) |
| 입력 | 승인된 요구, 결정(ADR-002, 010, 014, 016, 017, 018, 019, 036, 039), 실제 변경(커밋 전 `src`, 새 파일 포함), 테스트 결과(1151건, 실패 0, 건너뜀 1) |
| 읽지 않게 한 것 | 키가 든 프로필 설정 파일, `CLAUDE.local.md`, `docs/verification/` (요청문으로 금지함). 검토 전후 작업 폴더의 변경 없음 |
| 이전 검토 | Claude Code 하위 agent `reviewer` (판정 3번: `APPROVE WITH COMMENTS`, `REQUEST CHANGES`, `APPROVE WITH COMMENTS`) |

## 1. Codex 검토 원문

파일 링크만 저장소 안의 경로로 바꿈

### 판정
REQUEST CHANGES — `api_id`의 소수 입력이 정수로 변환될 수 있어 형식 오류 요구를 만족하지 못하고, 의도와 다른 행을 수정하거나 취소할 수 있습니다.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| R1 | Medium | [ApiCancelRequest.java](../../src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/dto/ApiCancelRequest.java), [ApiModifyRequest.java](../../src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/dto/ApiModifyRequest.java) | `api_id`에 기존 행 ID와 같은 정수부를 가진 JSON 소수를 보냄 | `api_id`를 `Long`으로 바로 역직렬화하며 소수→정수 강제 변환을 막는 설정이나 검증이 없습니다. 기본 Jackson 설정에서 소수부가 버려지면 형식 오류 0003 대신 기존 행을 대상으로 처리할 수 있습니다. | 소수형 `api_id`를 거절하도록 역직렬화 설정 또는 명시적 입력 검증을 추가하고, 취소·수정 API에 소수 입력 회귀 테스트를 추가하세요. |

### 확인했지만 문제 없던 것
- 등록·수정·취소 모두 `LOCK TABLE` 실행 뒤에 첫 DB 조회를 시작하며, `ApiService`의 reactive `@Transactional` 경계 안에서 실행됩니다.
- 컨트롤러는 저장 UseCase가 완료된 뒤에만 `RouteUseCase.reload()`를 호출합니다.
- 관리 API는 기본 설정에서 꺼져 있고, 활성화 시 Authorization Bearer를 검증한 뒤 common 발급처만 통과시킵니다. 쿠키만 있으면 403, 없는 토큰이나 잘못된 Bearer는 401으로 처리합니다.
- 라우트 저장 검증과 적재 검증은 같은 형식·충돌 판정 메서드를 사용합니다.
- 요청 경로의 인코딩·세미콜론 사례와 인증·재적재 관련 테스트가 추가되어 있습니다.

### 확인하지 못한 것
- 테스트는 직접 실행하지 않았습니다. `./gradlew --offline build` 결과와 1151건 성공·1건 건너뜀은 요청문에 제공된 결과로만 확인했습니다.
- 개발 서버와 실제 common 토큰, 개발 DB 계정 권한, 여러 인스턴스 동작, 커밋 도중 시간 초과·연결 끊김, DB 장기 장애는 미검증입니다.

## 2. 지적 처리

| ID | 처리 | 근거 |
|---|---|---|
| R1 | 기각 (코드를 그대로 둠). `guide/api.md` 관리 API 절에 동작을 적음 | 사실은 맞음: 같은 Jackson으로 재현하면 `3.9`가 `3`이 됨. `"3.9"`, `"abc"`, `true`는 거절됨. 하지만 기존 서비스도 같음: 이 변환을 막는 설정이 하나은행 0개, 산업은행 0개, 우리은행은 `rule`의 `StrictJsonFormat` 하나이고, 비교 대상인 하나은행 common `EntityCancelRequest`, `EntityModifyRequest`도 번호가 `Long`임. WebFlux 때문이 아닌 예외는 두지 않음 (ADR-018) |
