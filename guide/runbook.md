# 운영 가이드 (초안)

- 상태: 초안. 개발 서버 첫 배포 전에 쓴 문서이며, 서버에서 확인한 내용은 "확인함"으로 따로 표시합니다. 표시가 없는 절차는 서버 미확인입니다.
- 설정 값·환경 변수는 [configuration.md](configuration.md), 구성은 [architecture.md](architecture.md)를 봅니다.
- 이 문서에는 서버 주소·IP·비밀 값을 적지 않습니다.

## 1. 배포 구성

| 항목 | 값 | 누가 만듦 |
|---|---|---|
| SVN 경로 | `tradegene_woori/api_gateway` | 개발 |
| 빌드 정의 | 모듈 폴더의 `Jenkinsfile`·`Dockerfile` | 개발 |
| Jenkins 잡 | 모듈마다 1개 | 인프라 |
| 이미지 | `<레지스트리>/<저장소>/api_gateway:latest` (`Jenkinsfile`의 `BASE_NAME` + `SITE`. 게이트웨이는 `SITE = ""`, 인프라가 r16625에서 바꿈) | Jenkins |
| 배포 이름·서비스 이름 | `api-gateway` (`BASE_NAME`의 `_`를 `-`로) | 인프라 (helm 템플릿) |
| 경로 | `/app/api-gateway` (HTTPRoute가 앞부분을 떼고 `X-Forwarded-Prefix`로 알려 줌) | 인프라 (helm 템플릿) |
| 포트 | 8000 | 개발 (설정) · 인프라 (values) |
| 복제 수 (개발 서버) | 1 | 인프라 (values) |
| namespace | 기존 MSA와 같음 (하위 호출 주소 `http://<서비스명>:8000` 전제) | 인프라 |

- helm 템플릿·값 파일과 첫 설치, Jenkins 잡 생성은 인프라 담당 업무입니다. 개발 쪽은 요청 내용만 정리합니다.

## 2. 배포 흐름

1. 로컬에서 테스트를 돌립니다 (`README.md` "테스트 실행"). Jenkins는 테스트를 건너뛰고 빌드하므로(`build -x test`) 커밋 전 로컬 테스트가 유일한 검증입니다.
2. SVN에 커밋합니다. Jenkins 잡이 생긴 뒤부터는 커밋하면 개발 서버에 자동 배포됩니다.
3. Jenkins가 처리합니다: 빌드 → 이미지 빌드·push → `rollout restart deploy api-gateway`.
4. 쿠버네티스가 새 파드를 띄우고 검사(아래 3절)를 통과하면 요청을 보냅니다.

- 문서(`README.md`·`guide/`·`docs/`)와 테스트(`src/test`)는 SVN에 올리지 않습니다 (`svn:ignore`) → 문서만 고쳐서는 재배포되지 않습니다.

## 3. 기동 확인

| 경로 (게이트웨이 기준) | 기대 결과 |
|---|---|
| `/metrics/health/readiness` | 200, `{"status":"UP"}` |
| `/metrics/health/liveness` | 200 |
| `/metrics/prometheus` | 200, 지표에 `application="api-gateway"` 태그 |

- 확인함 (2026-12-17): 개발 서버 게이트웨이 전용 주소(인프라가 알려 준 NodePort, 기존 화면 주소와 다름)로 호출 → readiness·liveness 200, 지표에 `application="api-gateway"` 있음
- 개발 서버 주소 = 인프라 담당자가 알려 준 게이트웨이 주소 (문서에 IP를 적지 않음). 그 주소로 오는 요청은 모두 게이트웨이가 받음 → 경로 앞에 `/app/api-gateway`를 붙이지 않음

  ```powershell
  curl.exe -i "http://게이트웨이주소/metrics/health/readiness"
  curl.exe -i "http://게이트웨이주소/metrics/health/liveness"
  curl.exe -s "http://게이트웨이주소/metrics/prometheus" | Select-String 'application="api-gateway"' | Select-Object -First 1
  ```

- 서비스 연결 확인: 로그인해 받은 토큰으로 `GET /app/<서비스>/metrics/health/readiness`를 부릅니다. 데이터를 바꾸지 않고 서비스 이름, 포트, 경로를 한 번에 확인합니다. 200이면 연결됨, 503 `1005`이면 연결 실패
- 연결된 서비스(`/app/<서비스>/...`)를 토큰 없이 부르면 401 `1001`, 등록되지 않은 경로는 404 `1003`이면 정상
- 기존 화면 주소의 `/app/api-gateway/...`는 게이트웨이로 가지 않음 (307 → `/sign-in`, 화면(web)이 받음)
- PowerShell에서는 `curl` 대신 `curl.exe`를 씁니다. 화면을 공유할 때는 주소의 IP를 가립니다.
- 기존 배포 템플릿의 검사 설정 (rule-query 기준, 게이트웨이 템플릿도 같게 요청)

| 검사 | 경로 | 시작 대기 | 주기 | 실패 허용 |
|---|---|---|---|---|
| startup | readiness | 20초 | 10초 | 10회 |
| readiness | readiness | 5초 | 5초 | 10회 |
| liveness | liveness | 30초 | 15초 | 3회 |

- Grafana에서 `application="api-gateway"`로 지표가 들어오는지 봅니다 (Prometheus는 파드 어노테이션으로 수집 대상을 찾음).

## 4. 원복

- 게이트웨이는 기존 경로를 대신하지 않습니다. 화면·외부 호출은 지금도 기존 경로로 바로 갑니다 → 게이트웨이가 멈춰도 기존 서비스에는 영향이 없습니다.
- 새 버전이 기동하지 않을 때
  1. 직전 정상 리비전으로 되돌리는 SVN 커밋을 합니다 (되돌림 커밋도 자동 배포됨).
  2. 급하면 인프라에 직전 이미지·배포로 되돌려 달라고 요청합니다 (개발 쪽은 kubectl·helm을 쓰지 않음).
- 게이트웨이로 트래픽을 보내기 시작한 뒤의 우회·전환 절차: 작성 예정 (적용·운영 가이드).

## 5. 자주 나는 문제

| 증상 | 원인 | 조치 |
|---|---|---|
| Jenkins `Modify starter` 단계에서 실패 | 기존 모듈 `Jenkinsfile`을 그대로 복사함. 게이트웨이는 `tradegene-starter`를 쓰지 않아 `build.gradle`에 바꿀 경로가 없음 | 게이트웨이 `Jenkinsfile`에는 그 단계가 없음. 다시 복사하지 않음 |
| 이미지 빌드에서 jar를 찾지 못함 | `Dockerfile`의 jar 이름이 `build/libs/api_gateway-1.0.0.jar`와 다름 | `settings.gradle` 이름·`build.gradle` 버전을 바꾸면 `Dockerfile`도 같이 고침 |
| 파드가 `Pending`에 머묾 | 기존 배포 템플릿은 같은 앱 파드를 한 노드에 두 개 이상 두지 않음 (Pod Anti-Affinity, 필수 조건) → 복제 수가 노드 수보다 많음 | 복제 수를 줄이거나 노드를 늘리도록 인프라에 요청 |
| 하위 서비스 호출 실패 (`http://<서비스명>:8000`) | 게이트웨이가 기존 MSA와 다른 namespace에 설치됨 | 같은 namespace로 설치를 요청 |
| 서버 로그에 경고가 안 보임 | 배포 템플릿이 `LOG_LEVEL=ERROR`를 넣음 | 정상. 4xx 거절은 접근 로그로 봄 |
| 기동 실패, 로그에 `jwt.common.secret 설정이 없거나 비어 있음` 또는 `… 최소 길이(64바이트)보다 짧음` | `application-<프로필>.properties`의 `jwt.common.secret` 값이 없거나 짧음 | common 모듈의 같은 프로필 `jwt.secret` 값을 넣고 다시 커밋 ([configuration.md](configuration.md) 2-3절) |
| 모든 요청이 401 `1001` | 게이트웨이 키가 common 키와 다름 (한쪽만 키를 바꿈) 또는 토큰 없이 호출 | 키 교체 절차(아래) 확인, 요청에 Bearer 또는 `test_token` 쿠키가 있는지 확인 |
| 기동 실패, 로그에 `jwt.gateway.secret` | 프로필 설정 파일에 게이트웨이 키가 없거나 48바이트 미만 | 새 무작위 값을 넣고 다시 커밋 ([configuration.md](configuration.md) 2-3절) |
| 기동 실패, 로그에 `jwt.web-session.secret` | 프로필 설정 파일에 웹 세션 키가 비어 있음 | 화면의 같은 환경 `NEXTAUTH_SECRET` 값을 넣고 다시 커밋 ([configuration.md](configuration.md) 2-3절) |
| 기동 실패, 로그에 `gateway.cors.allowed-origins` | 줄이 없거나 주소 모양이 아님 (`*`, 끝의 `/`, 경로) | `http://호스트:포트` 모양으로 고침 |
| 화면 요청이 모두 403, 접근 로그의 `errorCode=-` | 화면 주소가 `gateway.cors.allowed-origins`에 없음 | 브라우저의 `Origin` 값과 프로토콜, 포트까지 같은지 비교 |
| 화면 요청이 모두 401, `reason=SIGNATURE_INVALID` | 웹 세션 키가 화면과 다름 (한쪽만 바꿈) | 두 값을 맞춤 |
| 웹소켓이 연결되자마자 끊김 | 하위 `websocket` 서비스가 꺼져 있음 | 하위 서비스 상태 확인 |
| 로그인이 503 `1005` | common에 연결하지 못함, common 오류, 또는 `jwt.common.secret`이 common과 다름 | 로그의 `common 로그인 호출 실패` 줄을 봄. 그 줄이 없으면 common 토큰 확인 실패 → 키 비교 |
| 로그인이 401 `1001` | 없는 사번, 비밀번호 오류, 5회 초과로 잠김, 사용 정지 | 화면에서 로그인되는지 확인. 반복해서 시도하지 않음 (5회면 잠김) |
| 503 `1005` (라우트) | 하위 서비스가 떠 있지 않거나 이름, 포트, namespace가 다름 | 하위 서비스 상태 확인 |
| 504 `1006` (라우트) | 하위 서비스가 130초 안에 답하지 않음 | 하위 서비스는 요청을 계속 처리했을 수 있음 → 주문이면 주문 상태를 먼저 조회. 다시 보내지 않음 (ADR-034) |

### 5-1. 추적 ID로 요청 찾기

1. 응답 헤더 `trace_id` 값을 받습니다. 게이트웨이가 만든 오류 응답에도 있습니다.
2. Grafana의 Loki에서 `service_name`을 `api-gateway`로 고르고 그 값으로 검색합니다. 접근 로그 1줄이 나옵니다.
3. `route`로 어느 서비스로 갔는지 보고, 그 서비스의 로그에서 같은 값으로 검색합니다.

| 접근 로그 | 볼 곳 |
|---|---|
| `errorCode=1001` | `reason` 칸 ([authentication.md](authentication.md) 4절) |
| `errorCode=1005`, `1006`, `9999` | 같은 추적 ID의 게이트웨이 ERROR 로그 |
| `errorCode=-`, `status`가 4xx나 5xx | 하위 서비스가 준 오류 → 하위 서비스 로그 |
| `end=aborted` | 응답을 보내던 중 시간 초과(`errorCode=1006`)이거나 하위 서비스가 끊음(`errorCode=-`). 추적 ID가 붙은 게이트웨이 ERROR 로그는 없음 → 하위 서비스 로그 |
| `end=cancel` | 클라이언트가 먼저 끊음 → 부르는 쪽의 시간 제한. 로그인 본문을 보내다 끊으면 `게이트웨이 내부 오류` ERROR 로그도 함께 남지만 게이트웨이 고장이 아님 |

- `trace_id`를 모르면 `access method=`로 검색해 시각, `uri`, `userId`로 좁힙니다.
- 개발 서버에서 하위 서비스 로그까지 이어지는지는 서버 미확인입니다.

### 5-2. 키 바꾸기

- 게이트웨이 토큰을 모두 무효로 만들기: `jwt.gateway.secret`을 새 무작위 값으로 바꿔 배포합니다. 모든 SDK 사용자가 다시 로그인해야 합니다. 한 사람만 막는 기능은 없습니다.
- 웹 세션 키: 화면의 `NEXTAUTH_SECRET`과 게이트웨이의 `jwt.web-session.secret`을 함께 바꿔 배포합니다. 화면 사용자는 다시 로그인해야 합니다.
- 키 교체: common·auth·게이트웨이 세 모듈의 키 값을 함께 바꿔 배포합니다. 하나라도 어긋나면 그 발급처 토큰을 모두 거절합니다 (ADR-023).

## 6. 장애 대응

- 하위 서비스 연결 실패와 시간 초과: 5절 표의 503, 504 줄
- Redis·DB 장애 때의 동작과 대응: 작성 예정 (해당 기능 구현 때).
