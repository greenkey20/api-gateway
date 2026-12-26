# ADR-029 JWT 서명 키 위치 — 프로필 설정 파일에 직접, 그 파일들은 Git 제외

| 항목 | 내용 |
|---|---|
| 상태 | 채택 (ADR-031로 보완: 같은 파일에 `jwt.auth.issuer`) |
| 결정일 | 2026-12-22 |
| 결정자 | 사용자 (선택지 B) |
| 관련 | P2-4, P3-1, open-questions Q1·Q21, 모듈 `CLAUDE.md` 7·10-1·10-6절 |

## 1. 배경 (Context)

- 게이트웨이는 common(HS512)과 auth(HS256)가 발급한 JWT의 서명을 확인하므로 두 발급처의 서명 키가 필요함
- 확인됨(소스): common·auth는 키를 모든 프로필 `application*.properties`에 직접 적고 별도 키 파일·`spring.config.import`가 없음. 두 모듈의 설정 파일은 한글이 없는 ASCII. helm deployment에도 JWT용 env·Secret 칸이 없음
- 확인됨(소스): common은 dev와 prod 키 값이 같음 (값은 보지 않고 해시로 비교). 보고됨(12/17 사용자 소스 확인): kdb와 woori 사이트의 키 값도 같음
- 사용자 의견: 기존 MSA와 패턴을 똑같이 맞추는 편이 좋음

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템과 같은 모양: 인계자가 common·auth와 같은 위치에서 키를 찾음, 기존에 없던 장치(`spring.config.import`) 제거
- 개인 Git 저장소에 회사 서명 키를 넣지 않음 (모듈 `CLAUDE.md` 10-1절)
- 한 번 Git 커밋에 들어간 키는 이력에서 지우기 어려움
- 같은 키가 이미 common·auth 설정 파일로 SVN에 있음 → 게이트웨이에 적어도 노출 범위가 늘지 않음

## 3. 대안 (Alternatives)

### A. 키 줄만 별도 파일(`spring.config.import`), 그 파일만 Git 제외
- 장점: 나머지 설정(포트·CORS·라우트)의 변경 이력이 Git에 남음
- 단점: 기존 모듈에 없는 파일·장치가 1개 더 있음

### B. 키를 프로필 설정 파일에 직접, 그 파일들을 Git 제외 (선택)
- 장점: 기존 common·auth와 같은 모양, 키 파일·import 줄 없음
- 단점: `application-dev`·`-test`·`-prod.properties`의 다른 설정 변경이 Git 이력에 남지 않음 (SVN에만). Git 사본에는 이 세 파일이 없음

### C. 환경 변수 + Kubernetes Secret
- 장점: 키가 소스와 SVN 이력에 없음, 키 교체 = Secret 변경 + 재시작
- 단점: 인프라에 Secret 생성과 deployment env 추가를 따로 요청해야 함, 기존과 방식이 다름

## 4. 결정 (Decision)

- B 채택
- 키 위치 = `src/main/resources/application-<프로필>.properties` (`dev`·`test`·`prod`)의 `jwt.common.secret=` 줄
  - 설정 키는 발급처별로 나눔 (`jwt.common.secret`, `jwt.auth.secret`). 값이 같아도 칸은 따로 두고, 운영 키가 같다고 가정하지 않음 (모듈 `CLAUDE.md` 3절). common·auth의 `jwt.secret` 한 개와 이름이 다름 → 게이트웨이는 두 발급처 키를 함께 읽기 때문
  - 값 = common의 같은 프로필 `jwt.secret` 값 (AI가 파일 사이에서 값을 화면에 내지 않고 옮김, 2026-12-22 사용자 요청)
- 형상 관리
  - SVN: 세 파일 모두 키 값을 넣어 커밋 (개발 서버 이미지에 들어가야 함)
  - Git: `application-dev*`·`application-test*`·`application-prod*.properties`를 `.gitignore`, 이미 추적하던 dev·test는 추적 해제 (`git rm --cached`, 이전 Git 이력에는 키 없음)
- 키가 없거나 비었거나 최소 길이(HS512 64바이트, HS256 32바이트)보다 짧으면 다른 값으로 대신하지 않고 기동 실패 (`JwtConfig`)
- 실제 키 값은 사용자가 넣고, 테스트는 테스트 리소스의 가짜 키를 씀. 새로 받은 Git 사본에서도 테스트가 통과함
- 모듈 `CLAUDE.md` 7·10-1절, `CLAUDE.local.md` 4절 문장을 이 결정에 맞게 고침 (2026-12-22 사용자 결정)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 키 위치·모양이 기존 MSA와 같음 (이름만 발급처별)
- 키 파일 누락으로 기동이 실패하는 경우가 하나 줄어듦

### 감수할 것 (Negative)
- dev·test·prod 설정 변경 이력이 Git에 없음 → 변경 이력은 SVN 로그로 봄
- Git 사본에서 dev·test·prod 프로필로 기동하려면 SVN에서 세 파일을 받아야 함 (테스트는 테스트 리소스의 가짜 키라 영향 없음)

### 남은 위험 (Risks)
- 키 교체 = common, auth, 게이트웨이를 함께 고쳐 배포. 한쪽만 바꾸면 게이트웨이가 그 발급처 토큰을 모두 거절함 (`guide/runbook.md`)
- 운영에서 환경 변수로 키를 덮어쓰는지 모름 (Q1)
- prod 키 값이 소스 반입 묶음에 들어감 (기존 common·auth와 같음)
- `.gitignore`를 잘못 고치면 키가 든 파일이 Git에 올라감 → 커밋 전 `git check-ignore`로 확인

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR29-001 | Git 커밋 대상 확인 | 세 프로필 설정 파일이 무시되고 커밋 diff에 키 값 없음 | 통과 (12/22, `git check-ignore`, 커밋 diff 검사) |
| ADR29-002 | 세 파일의 키 줄 | `jwt.common.secret` 1줄, 64바이트, `spring.config.import` 없음 | 통과 (12/22, 값은 보지 않고 줄 수·길이만 확인) |
| ADR29-003 | 키 파일 없는 상태로 전체 테스트 | 통과 | 통과 (로컬 12/22, `gradlew.bat --offline build` 251건 / 실패 0) |
| ADR29-005 | 키 없음, 빈 값, 63바이트 | 기동 실패, 문구에 키 이름만 | 통과 (로컬 12/22 `JwtConfigTest`) |
| ADR29-004 | 개발 서버 dev 프로필 기동·실제 common 토큰 통과 | 통과 | 확인됨(실행) (2026-12-24 개발 서버: 기동, SDK 로그인 때 common이 준 토큰 검증 통과) |

## 7. 다시 검토할 조건

- 인계받는 쪽이 Git으로 설정 이력을 관리하겠다고 하면 A(키만 별도 파일)로 되돌리는 것을 검토

## 8. 참고 (References)

- `guide/configuration.md` 2-3절, `.gitignore`
