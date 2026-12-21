# ADR-008 관리 화면 하위 경로 `/admin`과 게이트웨이 예약 경로

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-14 |
| 결정자 | 사용자 |
| 관련 | 이슈 #1 (P0-3), `docs/ai-context/admin-ui.md`·`repository-overview.md` 5절, open-questions Q24, ADR-009 |

## 1. 배경 (Context)

- 확인됨(소스) 개발 서버 앞단 HTTPRoute 규칙
  - 모든 모듈 = `PathPrefix /app/<서비스명>`, 앞부분을 떼고(`ReplacePrefixMatch /`) `X-Forwarded-Prefix`를 붙임
  - `web`만 `/` (`k8s/helm/tradegene/*/templates/*/httproute.yaml`)
- 따라서 게이트웨이 외부 경로 = `/app/api-gateway`, 게이트웨이 애플리케이션이 받는 경로 = `/` 아래
  - 이 한 경로 공간을 관리 화면·관리 API·지표·하위 전달이 함께 씀 → 어느 앞부분을 누가 쓰는지 먼저 정해야 함
- 확인됨(소스) 내장 관리 화면 선례 (exture·algorithm_matching_engine)
  - 템플릿 `admin/…`
  - `server.forward-headers-strategy=framework` + `@{}` 링크 (admin-ui.md 1·2절)

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성
  - 선례 구조
  - 4절 약속 #9(`/metrics/...`)·#12(`/api/<자원>/...`)
- 경로 충돌 방지: 하위 서비스 API도 `/api/<자원>` 꼴
- 운영 단순성: 앞단 설정 추가 없이 게이트웨이 안에서 나눔

## 3. 대안 (Alternatives)

### A. `/admin` (선택)

- 장점
  - 선례 템플릿 폴더 이름과 같음
  - 뜻이 분명함
- 단점
  - 하위 서비스 중 `admin`이라는 이름이 생기면 전달 경로와 겹칠 수 있음 → 전달 규칙에서 막음

### B. `/ui` 또는 `/console`

- 장점: 관리 API와 이름이 확실히 갈림
- 단점: 선례 없음, 템플릿 폴더 이름과 경로가 달라짐

### C. 화면 전용 HTTPRoute 별도 (`/app/api-gateway-admin`)

- 장점: 화면과 전달 경로가 완전히 분리됨
- 단점
  - 인프라에 경로를 하나 더 요청해야 함 (`k8s`는 이 모듈이 고치지 않음)
  - 서비스 이름 규칙(폴더 이름 = 배포 이름)과 맞지 않음

## 4. 결정 (Decision)

- 관리 화면 하위 경로 = `/admin` → 외부 주소 `/app/api-gateway/admin/...`
- 게이트웨이 예약 경로 (게이트웨이 자신이 처리, 하위로 전달하지 않음)

| 앞부분 | 용도 | 근거 |
|---|---|---|
| `/admin/**` | Thymeleaf 관리 화면 | 이 ADR |
| `/api/**` | 게이트웨이 관리 API (`register·modify·cancel·scroll`) | `CLAUDE.md` 4절 #12 |
| `/metrics/**` | 지표·헬스 | `CLAUDE.md` 4절 #9 |

- 하위 전달 경로는 위 세 앞부분과 겹치지 않게 정함
  - 서비스명 같은 접두어를 둘지 등 전달 경로의 실제 모양은 라우팅 설계에서 정함 (미결)
  - 겹치지 않게 막는 방식 = 전역 필터 1개 (ADR-024에서 정함)
- 링크는 선례처럼 `forward-headers-strategy=framework` + `@{}`로 만들어 `/app/api-gateway`가 자동으로 붙게 함

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 앞단 설정은 HTTPRoute 1개(`/app/api-gateway`)로 충분
- 예약 경로가 먼저 정해져 라우팅·관리 API 설계가 그 위에서 진행됨

### 감수할 것 (Negative)

- 하위 전달 경로에 접두어 규칙이 필요해짐 (하위 서비스 `/api/...`와 충돌하지 않게)

### 남은 위험 (Risks)

- `/admin`·`/api` 인가(누가 부를 수 있는지)는 정하지 않음 → open-questions Q24
- `X-Forwarded-Prefix`를 믿는 설정이라 앞단을 거치지 않은 요청이 이 헤더를 꾸밀 수 있음
  - 영향은 링크 경로에만 있음 (가정, 관리 화면 구현 때 확인)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR8-001 | 개발 서버 `/app/api-gateway/admin` 접속 | 화면 표시, 링크·정적 자원 경로에 `/app/api-gateway` 포함 | 미확인 (관리 화면 구현 뒤) |
| ADR8-002 | 예약 앞부분(`/admin`·`/api`·`/metrics`) 요청 | 하위로 전달되지 않음 | 통과 (`ReservedPathFilterTest` 21건, 로컬 12/18, ADR-024). 개발 서버 미확인 |

## 7. 다시 검토할 조건

- 하위 서비스 이름 중 `admin`·`api`·`metrics`가 전달 접두어로 필요해질 때
- 관리 화면을 tradegene-web으로 옮길 때 (1/8 이후)

## 8. 참고 (References)

- `docs/ai-context/admin-ui.md` 1·2·5절
- `docs/ai-context/repository-overview.md` 5절 HTTPRoute
