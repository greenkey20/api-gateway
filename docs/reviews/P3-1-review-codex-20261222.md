# P3-1 common JWT 검증 — Codex 교차 검토

| 항목 | 내용 |
|---|---|
| 작업 | P3-1 common JWT 검증 (서명·만료·쿠키) |
| 검토 도구 | Codex CLI 0.177.4 (모델 gpt-6-luna), `codex exec --sandbox read-only --ephemeral`, 2026-12-22 |
| 호출 | 메인 세션 실행, 호출 전 요청문·보낼 범위 사용자 확인 (2026-12-22). 1차 시도는 사용 한도 초과로 결과 없이 종료 → 사용자가 한도 해결 뒤 재실행 |
| 읽기 전용 확인 | 검토 전후 `git status --short` 같음 (파일 변경 없음) |
| 입력 4가지 | 완료 조건(AUTH-001·003·004·005·008·009·019), 계획(ADR-011·023·027·028, `guide/authentication.md`), 실제 diff(`git diff main -- src build.gradle .gitignore` + 새 파일 14개, 서명 키 파일 열지 않음), 테스트 결과(구현 전 39건 실패 확인 → 248건 / 실패 0, 로컬) |
| 이전 검토 | Claude reviewer 1차 조건부 승인(R1 중간: 쿠키 제거와 파서 불일치) → R1 수정 → 재검토 승인 (남은 낮음·참고 L1~L4). 요약 = 노션 tasks P3-1 `## 검토` |

## 1. Codex 검토 원문

### 판정
APPROVE WITH COMMENTS — 확인한 구현에서 요구 위반은 찾지 못했으며, 따옴표가 포함된 쿠키 값 처리는 실행 검증 범위 밖임.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| C1 | Low | `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/JwtAuthenticationFilter.java:120` | `test_token` 또는 다른 쿠키 값이 따옴표로 감싸진 요청을 보냄 | 하위 `Cookie` 헤더는 WebFlux의 `request.getCookies()` 파싱 결과를 `name=value`로 재구성함. 따옴표 값에서 파서의 해석과 재구성 결과가 기대와 같은지는 이번 검토에서 확인되지 않음 | 따옴표 값의 파싱·전달 동작을 테스트로 확인하고, 자격 증명 토큰이 어떤 형태로든 하위 요청에 남지 않는지 검증 |

### 확인했지만 문제 없던 것
- `alg`는 `SigningKeyResolver`에서 HS512와 일치할 때만 키를 반환하고, `zip`은 압축 코덱을 선택하기 전에 거절함. `exp` 필수 여부도 파싱 뒤 별도로 확인함.
- Authorization이 있으면 Bearer 형식 또는 헤더 중복 여부와 관계없이 쿠키로 대체하지 않음. Authorization이 없을 때는 `test_token` 하나만 허용하고 `jwt_token`만 있거나 두 쿠키가 함께 있으면 거절함.
- 통과 요청은 `user_id`·`employee_number`를 제거 후 검증 결과로 채움. `entity_id`·`portfolio_id`는 유지하고 Authorization 및 인증 쿠키는 하위 전달에서 제외함.
- 인증 실패는 하위 호출 전에 `DomainException(ERROR_1001)`로 종료됨. 확인한 예외 처리 코드는 인증 실패 로그에 토큰이나 예외 원문을 넣지 않고 공통 오류 응답을 생성함.
- 테스트 코드는 헤더 위조, 자격 증명 우선순위, 알고리즘·서명·만료·클레임 실패와 하위 호출 건수를 확인하도록 구성되어 있음.

### 확인하지 못한 것
- 검토 중 테스트를 실행하지 않음. 요청에 기재된 로컬 빌드 결과는 제공된 실행 결과로만 확인함.
- dev·test·prod 프로필의 실제 기동, 개발 서버, 실제 common 토큰, 따옴표 쿠키 값 처리는 미확인.

## 2. 지적 처리 (reviewer·Codex 통합)

| ID | 출처 | 심각도 | 내용 | 처리 | 근거 |
|---|---|---|---|---|---|
| R1 | reviewer | 중간 | 쿠키 제거와 파서 불일치 → 토큰이 하위로 남음 | 채택·반영 | 재현 6건 중 4건 실패 확인 → 파싱 결과로 Cookie 재구성 → 통과, reviewer 재검토 해소 |
| R3 | reviewer | 낮음 | 테스트 공백 (`userId` 007·대소문자 쿠키·401 CORS) | 채택·반영 | 테스트 추가, 모두 통과 (CORS는 코드 수정 없이 이미 붙음) |
| R6 | reviewer | 참고 | 주석 용어 "시험" | 채택·반영 | 코드 주석·ADR-028 |
| C1 = L2 | Codex·reviewer | 낮음 | 따옴표로 감싼 쿠키 값 처리 미검증 | 채택·반영 | 두 검토가 같은 지점 지적, 테스트로 동작 고정·토큰 잔존 없음 확인 |
| L4 | reviewer | 참고 | 재현 테스트 401 경우의 하위 호출 0건 단언 | 채택·반영 | 단언 1줄로 의도 분명 |
| R2 | reviewer | 낮음 | 인증 실패 원인이 로그에 없음 | 보류 → P3-5 | 접근 로그 사유 코드 작업 범위 |
| R4 | reviewer | 참고 | 검증기 2개 때 주입 대상 지정 | 보류 → P3-2 | auth 검증기 추가 때 |
| R5 | reviewer | 참고 | 키 값의 `${`가 설정 해석 오류 문구에 나올 가능성 (가정) | 보류 | 실제 키 모양에서는 드묾, 후속 확인 후보 |
| R7 | reviewer | 참고 | 관리 쿠키 하위 전달 제거 | 보류 → 관리 쿠키 이름이 정해지는 작업 | ADR-010 작업 |
| L1 | reviewer | 낮음 | 형식이 잘못된 다른 쿠키가 하위로 가지 않음 | 수용 (동작 문서화) | `guide/authentication.md` 3절, 적용 때 실제 화면 쿠키 확인 |
| L3 | reviewer | 참고 | 바꾼 요청의 쿠키 목록 조회가 원래 쿠키를 돌려줄 수 있음 (가정) | 보류 → P3-5·P4 주의사항 | 이번 하위 전달은 헤더 기준이라 영향 없음 |

## 3. 재검토

- 2026-12-22, 같은 방식(`--sandbox read-only --ephemeral`), 같은 작업의 재검토라 사용자 확인 없이 실행·보고. 검토 전후 `git status --short` 같음
- 반영 내용: src/main 변경 없음, `CommonJwtAuthenticationTest`에 따옴표 쿠키 테스트 3건·하위 호출 건수 단언(reviewer L4) 추가. 전체 251건 / 실패 0 (로컬)

### Codex 재검토 원문

#### 판정
APPROVE — 추가된 테스트가 따옴표 쿠키의 파싱·전달과 자격 증명 토큰 제거를 고정하며 새 결함은 확인하지 못했습니다.

#### 지적별 해소 여부
| ID | 해소 여부 | 근거 (파일:줄) |
|---|---|---|
| C1 (Low) | 해소 | 따옴표 값 전달 모양과 따옴표 `test_token` 제거·검증을 확인했습니다. 하위 헤더 전체의 토큰 제거는 `assertNoTokenDownstream`으로 확인합니다. `CommonJwtAuthenticationTest.java:257`, `CommonJwtAuthenticationTest.java:265` |

#### 새 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| 없음 | — | — | — | — | — |

#### 확인하지 못한 것
- 테스트 재실행은 미실행. 전체 빌드 251건, 실패·오류 0건은 요청문에 보고된 결과입니다.
- 현재 작업 트리의 대상 파일 diff는 비어 있어, 앞선 변경 설명과 파일 내용으로 재검토했습니다.

### 처리
- C1 = L2: 해소 (Codex·reviewer 3차 모두 승인). 관찰 동작(따옴표가 빠진 채 전달, 따옴표 뺀 `test_token` 값으로 인증)은 `guide/authentication.md` 3절에 반영
- 2절 표의 "채택 (진행 중)" 2건(C1·L4) → 반영 완료
