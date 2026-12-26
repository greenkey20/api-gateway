# ADR-031 auth 토큰 `iss` 기대값 위치 — 프로필 설정 파일 `jwt.auth.issuer`

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-22 |
| 결정자 | 사용자 (선택지 A) |
| 관련 | P3-2, ADR-029 (서명 키 위치, 이 결정으로 설정 키 1개 보완), 모듈 `CLAUDE.md` 3·9절, open-questions Q1 |

## 1. 배경 (Context)

- auth 토큰은 `iss`가 꼭 있어야 하고 기대값과 같아야 함 (AUTH-006). common 토큰과 구분하는 근거이기도 함 (ADR-030)
- 확인됨(소스): auth는 `iss` 값을 코드 상수로 둠 (`JwtProvider`·`JwtUtil` 두 곳, 값이 같음). auth 설정 파일의 `jwt.issuer` 줄은 어떤 코드도 읽지 않고 값도 코드 상수와 다름
- 운영 키·클레임이 개발과 같다고 가정하지 않음 (모듈 `CLAUDE.md` 3절, Q1)

## 2. 결정 요인 (Decision Drivers)

- 운영 값이 다를 때 코드를 다시 빌드하지 않고 고칠 수 있어야 함
- 고객사 운영 설정을 Git에 두지 않음 (모듈 `CLAUDE.md` 9절)
- 값이 없으면 대체하지 않고 거절 (모듈 `CLAUDE.md` 2절)

## 3. 대안 (Alternatives)

### A. 프로필 설정 파일의 `jwt.auth.issuer` (선택)
- 장점: 설정만 고침, 키와 같은 자리(Git 제외 파일), 없으면 기동 실패로 막음
- 단점: auth의 모양(코드 상수)과 다름

### B. 게이트웨이 코드 상수
- 장점: auth와 같은 모양
- 단점: 값이 Git 소스에 들어감, 운영 값이 다르면 코드를 고쳐 다시 빌드

## 4. 결정 (Decision)

- A 채택. 설정 키 = `jwt.auth.issuer`, 위치 = `src/main/resources/application-<프로필>.properties` (`dev`·`test`·`prod`), 서명 키 `jwt.auth.secret`과 같은 파일 (ADR-029의 Git 제외·SVN 포함 규칙 그대로)
- 값 = auth 소스의 issuer 코드 상수. auth 설정의 `jwt.issuer` 값을 옮기지 않음 (값이 다름)
- 없거나 비면 기동 실패, 오류 문구에는 설정 키 이름만 (`JwtConfig`). 값 안에 풀리지 않는 `${…}`가 있을 때는 Spring의 문구에 값이 나올 수 있음
- 비교는 auth용 `JwtParser`의 `requireIssuer`로 함 (없으면·다르면 401 `1001`)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 운영 `iss`가 달라도 설정만 바꾸면 됨

### 감수할 것 (Negative)
- auth가 issuer 상수를 바꾸면 게이트웨이 설정도 함께 바꿔야 함 (키 교체와 같은 절차, `guide/runbook.md` 5절)

### 남은 위험 (Risks)
- auth 코드 상수와 게이트웨이 설정이 어긋나면 auth 토큰을 모두 거절함 (fail closed)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR31-001 | `jwt.auth.issuer` 없음·빈 값·공백 | 기동 실패, 문구에 키 이름만 | 통과 (로컬 12/23, `JwtConfigTest`) |
| ADR31-002 | `iss` 없음·다름·숫자 | 401 `1001` | 통과 (로컬 12/23, 단위·HTTP) |
| ADR31-003 | 세 프로필 설정의 `jwt.auth.issuer` = auth 코드 상수 | 일치 | 통과 (12/23, 값은 보지 않고 해시 비교) |
| ADR31-004 | 실제 auth 발급 토큰 | `iss` 통과 | 미확인 (서버 미확인) |

## 7. 다시 검토할 조건

- auth가 `jwt.issuer` 설정을 실제로 읽게 바뀌면 (값 출처를 설정으로 바꿈)
- 운영 환경 설정 방식이 정해질 때 (Q1)

## 8. 참고 (References)

- ADR-029, `guide/configuration.md` 2-3절, `commandservice/infrastructure/config/JwtConfig`
