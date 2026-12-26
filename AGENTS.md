# api_gateway — Codex 등 다른 AI 도구용 지침

이 파일은 안내판만 둔다. 규칙을 여기에 다시 쓰지 않는다.

## 규칙의 원천 (먼저 읽음)

1. `CLAUDE.md` — 모듈 개발 지침 (범위·인증 규칙·기존 시스템과의 약속·작업 절차·코드 규칙·형상 관리)
2. `CLAUDE.local.md` — 개인 작업 규칙 (노션 팀 스페이스 tasks·작업일지 기록·보안·하지 않는 일)
3. 부딪치면 `CLAUDE.md`의 `[중요]` → `CLAUDE.md` 나머지 → `CLAUDE.local.md` 순. 애매하면 사용자에게 물음

- 기존 패턴의 기준과 예외는 `CLAUDE.md` 5절을 따름
- Superpowers 적용 범위·우선순위는 모듈 `CLAUDE.md` 2절·6절을 따름

- 상위 폴더 문서(`../CLAUDE.md`, `../AGENTS.md`, 다른 모듈의 `CLAUDE.md`·`AGENTS.md`)는 읽지 않음 → 이 모듈과 무관한 알고리즘 개발용 문서
- 작업 위치는 이 폴더 한 곳만. 그 밖은 읽기만

## GitHub 이슈로 작업을 시작할 때

- 절차 = `.claude/skills/gateway-issue/SKILL.md` (Claude Code Skill 파일이지만 절차는 그대로 따름)
  - 이슈 읽기 → 노션 팀 스페이스 "API Gateway"의 tasks DB에서 행 찾기/만들기 → 목표·배경 기록 → 그날 작업일지 연결 → 되풀이 확인에서 멈춤 → 조사·계획 → 승인 게이트 → 구현·테스트 → 검토 → 문서
- 팀 스페이스에는 이직 등 개인 관점 내용을 쓰지 않음 (`CLAUDE.local.md` 2절)
- 팀 스페이스에는 GitHub(저장소·이슈 번호·URL·라벨·보드)을 쓰지 않음 → 작업은 tasks ID(`P?-?`)로 가리킴 (SKILL.md 첫머리)
- 노션 도구가 없으면 목표·배경·계획을 마크다운 초안으로 보이고 "노션 미반영"이라고 적음 (반영했다고 하지 않음)
- 이후 단계 순서·보고 양식 = `.claude/skills/gateway-feature/SKILL.md` A 모드, 역할 구분 = `.claude/agents/` (architect = 읽기만, developer = 승인된 범위만, reviewer = 읽기만)

## 검토 도구로 불렸을 때 (Codex·Antigravity)

- `CLAUDE.local.md`는 읽지 않음 (개인 규칙이라 외부로 보내지 않음). 위 "규칙의 원천" 2번보다 우선함
- 역할 = 읽기 전용 2차 검토. 파일을 만들거나 고치지 않고, 명령으로 상태를 바꾸지 않음 (빌드·테스트 실행도 요청문이 허락할 때만)
- 요청문의 입력 4가지(요구·계획·diff·테스트 결과)와 출력 형식을 따름. 양식 = `docs/reviews/README.md`
- 결과 파일·노션·커밋은 Claude Code 메인 세션 몫 → 검토 도구는 쓰지 않음
- 절차의 원천 = `CLAUDE.md` 6절 "다중 리뷰"

## 절대 하지 않는 일 (요약, 상세 = CLAUDE.md 2절·10-2절)

- 배포 명령 (kubectl 상태 변경·helm 설치/변경·Jenkins 빌드)
- 사용자 지시 없는 `git commit`·`git push`·`svn commit` (SVN 커밋 = 개발 서버 자동 배포)
- 기존 MSA·`tradegene-starter`·`tradegene-web` 수정, DB에 DDL·DML 실행
- 서명 키·토큰·비밀번호·내부 IP 출력·기록
