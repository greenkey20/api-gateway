# P4-1 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | P4-1 (API 목록 엔티티와 저장소, DB 연결 설정, 테스트용 PostgreSQL, BlockHound 예외 1개) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4` (모델 `gpt-6-luna`), `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-25 |
| 호출 | Claude Code 메인 세션 (사용자 확인) |
| 입력 | 승인된 요구(저장 규칙, `DB_URL` 해석, DB가 없을 때의 동작, BlockHound 예외 조건), 결정(ADR-002), 실제 변경(커밋 전 `build.gradle`과 `src`, 새 파일 포함), 테스트 결과(WSL 707건, 실패 0, 건너뜀 1) |
| 읽지 않게 한 것 | 키가 든 프로필 설정 파일, `CLAUDE.local.md`, `docs/verification/`, 상위 폴더. 실행 기록의 명령 4개에 이 파일을 연 것은 없음. 검토 전후 작업 파일의 변경도 없음 |
| 이전 검토 | Claude Code 하위 agent `reviewer` 2회 (1회차 REQUEST CHANGES 5건, 2회차 APPROVE WITH COMMENTS 3건. 모두 반영하거나 다음 작업으로 넘김) |

## 1. Codex 검토 원문

### 판정
APPROVE — 확인한 구현은 승인된 저장·설정 요구와 맞고, 차단할 결함을 찾지 못함

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|

### 확인했지만 문제 없던 것
- `DB_URL`은 허용한 JDBC URL 형식만 파싱하고, 파라미터·사용자 정보·여러 호스트·잘못된 포트를 거절함. 설정 오류 문구는 URL 값을 포함하지 않음.
- DB 연결은 풀을 처음 사용할 때 생성됨. DB 헬스는 헬스 응답에서 제외되어 DB가 없어도 게이트웨이 기동·헬스·로그인·라우트 전달이 가능하도록 구성됨.
- `ApiStoreImpl`은 등록 시 `cancel_yn=N`과 감사 필드를 채우고, 수정 시 `@InsertOnlyProperty`로 등록 감사 필드를 UPDATE에서 제외함. UTC 시각 정밀도와 사번 누락 오류도 테스트에 포함됨.
- BlockHound 허용 예외는 지정된 `NativePRNG$RandomIO.readFully` 한 곳이며, 이벤트 루프 스레드 이름 확인도 유지됨.
- 풀 획득·연결·SQL 제한 시간이 설정되어 있고, 저장소 테스트에 풀 고갈과 SQL 제한 시간 경우가 포함됨.
- 테스트 결과는 요청에 제공된 보고 기준으로 707건 중 실패 0, 건너뜀 1이며, 개발 DB 접속·파드 환경 변수·서버 기동은 미검증임. 이 리뷰에서는 테스트를 실행하지 않음.

### 확인하지 못한 것
- 개발 DB 및 파드 환경 변수에서의 실제 동작.
- 실제 서버 기동과 DB 장애 복구 뒤 첫 호출 실패 가능성.
- 관리 API와 정책 재적재 흐름에서의 DB 호출 동작. 해당 API·재적재 구현은 이번 변경 범위에 없음.

## 2. 지적 처리

- 지적 없음
