# ADR-029 JWT 서명 키 위치 — 프로필 설정 파일에 직접, 그 파일들은 Git 제외

| 항목 | 내용 |
|---|---|
| 상태 | 채택 (ADR-031로 보완: 같은 파일에 `jwt.auth.issuer`) |
| 결정일 | 2026-12-22 |
| 결정자 | 사용자 (선택지 B) |
| 관련 | P3-1, ADR-023 (이 결정으로 "키만 별도 파일·Git 처리 ①" 부분 대체), 모듈 `CLAUDE.md` 7·10-1·10-6절 |

## 1. 배경 (Context)

- ADR-023은 키 값을 기존 common·auth처럼 설정 파일에 두되, 키 줄만 `jwt-key-<프로필>.properties`로 나눠 `spring.config.import`로 읽고 그 파일만 Git에서 뺌 (Git 처리 ①)
- P3-1 구현 뒤 사용자 의견: 기존 MSA와 패턴을 똑같이 맞추는 편이 좋음 → 키를 `application-<프로필>.properties`에 직접 둠
- 확인됨(소스): common·auth는 키를 모든 프로필 `application*.properties`에 직접 적고 별도 키 파일·`spring.config.import`가 없음. 두 모듈의 설정 파일은 한글이 없는 ASCII

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템과 같은 모양: 인계자가 common·auth와 같은 위치에서 키를 찾음, 기존에 없던 장치(`spring.config.import`) 제거
- 개인 Git 저장소에 회사 서명 키를 넣지 않음 (모듈 `CLAUDE.md` 10-1절)
- 한 번 Git 커밋에 들어간 키는 이력에서 지우기 어려움

## 3. 대안 (Alternatives)

### A. ADR-023 유지 — 키 줄만 별도 파일, 그 파일만 Git 제외
- 장점: 나머지 설정(포트·CORS·라우트)의 변경 이력이 Git에 남음
- 단점: 기존 모듈에 없는 파일·장치가 1개 더 있음

### B. 키를 프로필 설정 파일에 직접, 그 파일들을 Git 제외 (선택)
- 장점: 기존 common·auth와 같은 모양, 키 파일·import 줄 없음
- 단점: `application-dev`·`-test`·`-prod.properties`의 다른 설정 변경이 Git 이력에 남지 않음 (SVN에만). Git 사본에는 이 세 파일이 없음

## 4. 결정 (Decision)

- B 채택. ADR-023의 "키 값은 설정 파일에" 결정은 유지하고, "키 줄만 별도 파일·키 파일만 Git 제외" 부분을 이 결정으로 바꿈
- 키 위치 = `src/main/resources/application-<프로필>.properties` (`dev`·`test`·`prod`)의 `jwt.common.secret=` 줄
  - 설정 키 이름은 ADR-023 보완 그대로 발급처별 (`jwt.common.secret`, P3-2에서 `jwt.auth.secret`). common·auth의 `jwt.secret` 한 개와 이름이 다름 → 게이트웨이는 두 발급처 키를 함께 읽기 때문
  - 값 = common의 같은 프로필 `jwt.secret` 값 (AI가 파일 사이에서 값을 화면에 내지 않고 옮김, 2026-12-22 사용자 요청)
- 형상 관리
  - SVN: 세 파일 모두 키 값을 넣어 커밋 (개발 서버 이미지에 들어가야 함)
  - Git: `application-dev*`·`application-test*`·`application-prod*.properties`를 `.gitignore`, 이미 추적하던 dev·test는 추적 해제 (`git rm --cached`, 이전 Git 이력에는 키 없음)
- `jwt-key-<프로필>.properties`와 `spring.config.import` 줄은 지움
- 키가 없거나 비었거나 UTF-8 64바이트 미만이면 기동 실패는 그대로 (ADR-023 보완, `JwtConfig`)
- 모듈 `CLAUDE.md` 7·10-1절, `CLAUDE.local.md` 4절 문장을 이 결정에 맞게 고침 (2026-12-22 사용자 결정)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 키 위치·모양이 기존 MSA와 같음 (이름만 발급처별)
- 키 파일 누락으로 기동이 실패하는 경우가 하나 줄어듦

### 감수할 것 (Negative)
- dev·test·prod 설정 변경 이력이 Git에 없음 → 변경 이력은 SVN 로그로 봄
- Git 사본에서 dev·test·prod 프로필로 기동하려면 SVN에서 세 파일을 받아야 함 (테스트는 테스트 리소스의 가짜 키라 영향 없음)

### 남은 위험 (Risks)
- ADR-023 남은 위험 그대로 (키 교체 = 세 모듈 동시, 운영 환경 변수 덮어쓰기 여부 모름)
- `.gitignore`를 잘못 고치면 키가 든 파일이 Git에 올라감 → 커밋 전 `git check-ignore`로 확인

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR29-001 | Git 커밋 대상 확인 | 세 프로필 설정 파일이 무시되고 커밋 diff에 키 값 없음 | 통과 (12/22, `git check-ignore`, 커밋 diff 검사) |
| ADR29-002 | 세 파일의 키 줄 | `jwt.common.secret` 1줄, 64바이트, `spring.config.import` 없음 | 통과 (12/22, 값은 보지 않고 줄 수·길이만 확인) |
| ADR29-003 | 키 파일 없는 상태로 전체 테스트 | 통과 | 통과 (로컬 12/22, `gradlew.bat --offline build` 251건 / 실패 0) |
| ADR29-004 | 개발 서버 dev 프로필 기동·실제 common 토큰 통과 | 통과 | 확인됨(실행) (2026-12-24 개발 서버: 기동, SDK 로그인 때 common이 준 토큰 검증 통과) |

## 7. 다시 검토할 조건

- 인계받는 쪽이 Git으로 설정 이력을 관리하겠다고 하면 A(키만 별도 파일)로 되돌리는 것을 검토

## 8. 참고 (References)

- ADR-023, `guide/configuration.md` 2-3절, `.gitignore`
