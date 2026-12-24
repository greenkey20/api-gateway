# ADR-009 개발 서버 배포 차트 요청안 — `tradegene-woori`에 `api-gateway` 추가

| 항목 | 내용 |
|---|---|
| 상태 | 기각 (2026-12-14) — 차트 선택은 인프라 소관. 12/11 결정 "helm 템플릿은 인프라가 작성·설치, 첫 SVN 커밋 때 MSA명·경로 전달"로 이미 정해져 있어 이 모듈이 정할 일이 아님 (아래 "기각 사유") |
| 결정일 | 2026-12-14 (작성), 같은 날 기각 |
| 결정자 | 사용자 |
| 관련 | 이슈 #1 (P0-3), open-questions Q10·Q21, `docs/ai-context/repository-overview.md` 5절, ADR-008 |

## 기각 사유

- 사용자 확인 (2026-12-14)
  - 배포 절차 = SVN 커밋 뒤 인프라 담당에게 배포를 부탁하는 것
  - 차트 선택·템플릿 작성·설치는 인프라가 함
  - 12/11 노션 결정 기록에도 같은 내용이 있음
- 이 ADR 아래 내용은 검토 기록으로 남김 (지우지 않음)
- 남는 것: 배포를 부탁할 때 덧붙일 말 2가지 (결정이 아니라 요청)
  - 기존 MSA와 같은 namespace로 부탁 → `http://<서비스명>:8000` 호출 전제
  - JWT 서명 키를 넘길 Secret이 필요한지 묻기 (Q21) → 1주차 골격에는 필요 없음

## 1. 배경 (Context)

- 게이트웨이를 개발 서버에 올리려면 helm 템플릿·값 추가를 인프라에 요청해야 함
  - 템플릿 작성·첫 설치·Jenkins 잡은 인프라가 하고, 이 모듈은 요청 내용만 정리함 (`CLAUDE.md` 2절)
- 확인됨(소스) 저장소 차트 6개 (`k8s/helm/tradegene/`)
  - `tradegene-woori` = 업무 MSA 28개 (연결 대상 `common`·`common-query` 등 포함, `web` 포함)
  - `tradegene-woori-dev` = `ifinfo-dev-tools` 1개 (개발 도구용)
  - 그 밖 = `-algo`·`-der`·`-fep`·`-fix`
- 확인됨(소스) 두 차트의 dev values `gateway.name`·`gateway.namespace`(HTTPRoute parentRef)가 같음
- 확인됨(소스) 차트 Jenkinsfile 범위
  - lint → package → Harbor push까지
  - ArgoCD refresh 단계는 주석 처리됨
  - ArgoCD 앱 설정(어느 차트를 어느 namespace에 설치하는지)은 저장소에 없음
- 모름: 개발 서버에 실제로 설치된 차트와 namespace

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성
  - 하위 서비스 주소 `http://<서비스명>:8000` (`CLAUDE.md` 4절 #10)은 같은 namespace를 전제로 함 (가정)
- 운영 복잡성: 요청·설치할 차트 수
- 원상 복구: 게이트웨이 항목만 빼면 기존 모듈에 영향이 없어야 함

## 3. 대안 (Alternatives)

### A. `tradegene-woori`에 추가 (선택)

- 장점
  - 연결 대상과 같은 차트 → 같은 namespace일 가능성이 높음 (가정)
  - 모듈별 칸 규칙(`replicas.<모듈>`·`service.microservice.<모듈>`)을 그대로 따름
- 단점
  - 업무 차트에 실험 모듈이 섞임
  - 차트 재배포 때 함께 렌더링됨

### B. `tradegene-woori-dev`에 추가

- 장점: 개발 도구 성격의 차트라 업무 차트와 분리됨
- 단점
  - 연결 대상과 namespace가 다르면 서비스명 호출이 실패함 (namespace 모름)
  - 개발 도구와 성격이 다름

### C. 새 차트

- 장점: 완전히 분리됨
- 단점: 인프라 작업(차트·Jenkins·ArgoCD 앱)이 가장 많음

## 4. 결정 (Decision)

- 인프라 요청안 = `tradegene-woori` 차트에 `api-gateway` 추가
  - 값 칸: `replicas.apiGateway`·`service.microservice.apiGateway`
  - 템플릿 3종: deployment·service·httproute
  - HTTPRoute: 기존 모듈과 같은 꼴 `/app/api-gateway`
- 요청할 때 인프라에 확인할 것
  - 실제 설치 차트·namespace (Q10)
  - JWT 서명 키 전달용 Secret (Q21)
- 요청 내용 정리는 P2-4에서 함
  - 이 ADR은 차트 선택만 다룸
  - helm 값은 고치지 않음

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 기존 모듈 칸 규칙을 따라 요청 내용이 짧아짐
- 항목을 빼면 원상 복구됨 (ADR-003 ADR3-002)

### 감수할 것 (Negative)

- 업무 차트에 게이트웨이 항목이 생김

### 남은 위험 (Risks)

- 실제 설치 차트·namespace가 가정과 다르면 하위 호출 주소 규칙(#10)을 다시 봐야 함
  - Q10에서 인프라 확인 전까지 "모름"으로 둠
- dev values의 DB 접속은 `plain` → 게이트웨이 비밀 값을 values 파일에 두지 않는 방법이 따로 필요함 (Q21)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR9-001 | 인프라에 설치 차트·namespace 확인 | `tradegene-woori`와 같은 namespace에 설치 | 미확인 (P2-4 요청 때) |
| ADR9-002 | 개발 서버 게이트웨이에서 `http://common-query:8000` 호출 | 연결 성공 | 확인됨(실행) (2026-12-24 개발 서버: `/app/common-query/metrics/health/readiness` 200) |

## 7. 다시 검토할 조건

- 인프라가 다른 차트나 다른 namespace를 정할 때
- 운영 적용을 협의할 때 (고객사 앞단이 달라짐)

## 8. 참고 (References)

- `docs/ai-context/repository-overview.md` 5절 (차트 구성·values 키·HTTPRoute)
- `docs/ai-context/open-questions.md` Q10·Q21
