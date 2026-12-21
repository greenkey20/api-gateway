# ADR-024 예약 경로 전달 차단 — 전역 필터 1개, Path 술어와 같은 기준으로 판정

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-18 |
| 결정자 | 사용자 (선택지 A). 판정 세부(점 조각·구분자 조각 거절)는 검토 지적 반영 (메인 세션, 가벼운 결정) |
| 관련 | P2-3, ADR-008 4절 보완 (대체 아님), P0-3에서 넘어온 일 |

## 1. 배경 (Context)

- ADR-008 4절은 `/admin/**`·`/api/**`·`/metrics/**`를 게이트웨이 예약 경로로 정하고 "하위로 전달하지 않음"이라 적었으나 강제 방식은 정하지 않음 (62~63행 미결)
  - 세 경로 = 게이트웨이 자신이 쓰는 곳: `/admin` 관리 화면, `/api` 관리 API(API 권한·정책 변경), `/metrics` 지표·헬스 (Prometheus·k8s)
  - 막는 장치가 없으면 넓은 라우트("모든 경로 → 어떤 서비스") 하나만 생겨도 이 경로 요청이 하위 서비스로 넘어감
  - 비유: 안내 데스크(게이트웨이)에 "관리실·전기실은 다른 층으로 안내하지 말 것"이라는 규칙만 붙어 있고 문을 지키는 사람이 없던 상태 → 이 필터가 문 앞을 지킴
- 확인됨(실행): 넓은 라우트(`Path=/**`)가 있으면 필터 없이 `/metrics/env`·`/api/x`·`/admin/x`·`/API/x`·`/%61pi/x`·`//api/x`가 하위(목 서버)까지 전달됨 (`ReservedPathFilterTest`, 수정 전 실패)
- 1차 구현(경로 전체 디코딩 후 `/`로 나눔)은 경로 매개변수(`/api;x=1/foo`)·점 조각(`/./api/x`)으로 우회됨 (검토 R-1·R-2, 수정 전 실패 확인)

## 2. 결정 요인 (Decision Drivers)

- 보안: 게이트웨이가 보는 경로와 하위가 처리하는 경로가 같아야 함 (판정 우회 금지, fail closed)
- 운영 복잡성: 라우트가 늘어도 한 곳에서 막음
- 이벤트 루프: 문자열 비교만

## 3. 대안 (Alternatives)

### A. 전역 GlobalFilter 1개 (선택)
- 장점: 모든 라우트에 적용, 라우트 정의 방식과 무관
- 단점: src/main 클래스 → SVN 커밋 = 개발 서버 재배포

### B. 라우트 정의·등록 때 Path 패턴 검사
- 장점: 잘못된 라우트를 등록 시점에 막음
- 단점: `/**`·`/{x}/**` 같은 패턴이 예약 경로와 겹치는지 해석이 어려움, P4 등록 검증과 겹침 → P4에서 A에 더할 수 있음

### C. 문서 규칙만
- 단점: 넓은 라우트 하나로 `/metrics/env` 등이 하위로 넘어감

## 4. 결정 (Decision)

- A 채택. `ReservedPathFilter` (`commandservice/infrastructure/adapter/gateway`, `GlobalFilter` + `Ordered.HIGHEST_PRECEDENCE`)
- 판정 기준 = `getPath().pathWithinApplication().elements()`의 `PathSegment.valueToMatch()` (퍼센트 디코딩·경로 매개변수 제거 값, 게이트웨이 `Path=` 술어·하위 Spring MVC가 매칭에 쓰는 값)
- 거절 (404 `1003`, 기존 전역 처리기 → WARN 1줄). 핵심 = 게이트웨이가 보는 경로와 하위 서비스가 실제로 처리하는 경로가 달라지는 틈을 없앰. 2~4행은 1행만 있을 때 검토에서 나온 우회 방법 (모두 수정 전 실패 확인됨(실행))

| # | 거절 조건 | 막는 우회 예 | 왜 문제인가 |
|---|---|---|---|
| 1 | 비어 있지 않은 첫 조각이 대소문자 무시로 `admin`·`api`·`metrics` | `/api/x`·`/API/x`·`/%61pi/x`·`//api/x` | 기본 규칙 (대소문자·인코딩·빈 조각으로 비켜 가지 못하게) |
| 2 | `valueToMatch()` 기준 판정 (위 판정 기준) | `/api;x=1/foo` | 문자열로는 첫 조각이 `api;x=1`이라 통과하나, Path 술어·하위는 `;` 뒤를 떼고 `api`로 봄 |
| 3 | 조각 중 하나라도 `.`·`..` | `/./api/x`·`/x/../api/y` | 첫 조각이 `.`·`x`라 통과하나, 경로를 정리(정규화)하는 하위에서는 `/api/...`가 됨 |
| 4 | 조각 중 하나라도 디코딩 값에 `/`·`\` 포함 | `/api%2Fx`·`/metrics%5Cenv` | 조각 하나(`api/x`)로 보여 통과하나, 하위가 풀면 `/api/x`가 됨 |

- 조각 단위 비교 → `/apix`는 통과
- 게이트웨이 자신의 처리기(actuator 등)는 라우트를 거치지 않아 이 필터와 무관
- 개발 서버 영향: 지금 `application*.properties`에 라우트가 없어 막을 요청이 없음 → 배포해도 동작 변화 없음 (확인됨(소스))

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- ADR-008 예약 경로가 코드로 강제됨, 라우트 모양과 무관

### 감수할 것 (Negative)
- 점 조각·인코딩된 구분자가 든 정상 하위 경로도 404 (fail closed)
- 잘못된 퍼센트 인코딩(`/%zz/x`)은 필터 전에 웹 계층이 400·빈 본문으로 거절 → 공통 응답 형식이 아님 (확인됨(실행))

### 남은 위험 (Risks)
- `forward-headers-strategy=framework`(ADR-008 4절)를 켜면 `X-Forwarded-Prefix`가 contextPath가 됨 → `pathWithinApplication` 기준이라 영향 없을 것으로 봄 (가정) → 설정을 켜는 작업에서 꾸민 헤더 + `/api` 테스트
- 하위 전달 경로의 실제 모양(접두어)은 여전히 미결 (ADR-008)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR8-002 | 넓은 라우트에서 예약 앞부분·우회 형태(`;`·점 조각·`%2F`·`%5C`·대소문자·인코딩·빈 조각) 요청 | 404 `1003`, 하위 0건 | 통과 (`ReservedPathFilterTest` 21건, 로컬 12/18) |
| ADR24-001 | `/apix/y`·actuator `/metrics/health` | 전달·200 유지 | 통과 (같은 테스트) |

## 7. 다시 검토할 조건

- 하위 서비스 이름 중 `admin`·`api`·`metrics`가 전달 접두어로 필요해질 때 (ADR-008 7절)
- 정상 하위 경로에 점 조각·인코딩된 구분자가 필요해질 때

## 8. 참고 (References)

- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/ReservedPathFilter.java`
- `src/test/java/com/tradegene/api_gateway/ReservedPathFilterTest.java`
- Spring Framework `PathContainer.PathSegment#valueToMatch`
