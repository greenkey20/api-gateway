# 운영 가이드 (초안)

- 상태: 초안. 서버에서 확인한 내용은 "확인함"과 날짜로 표시합니다. 표시가 없는 절차는 서버 미확인입니다. "작성 예정"은 괄호 안의 작업이 끝나면 채웁니다.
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

### 2-1. 새 서비스 연결

- 이미 연결된 서비스의 API는 추가할 것이 없습니다. 라우트가 서비스 단위(`/app/<서비스>/**`)라 새 API도 바로 부를 수 있습니다. 연결된 서비스 목록은 [configuration.md](configuration.md) 5절에 있습니다.
- 고칠 파일이 두 저장소에 나뉘어 있습니다. 프로필 설정 파일은 SVN에만, `DevRouteConfigTest`와 `guide/`는 Git에만 있습니다.
- 새 서비스를 연결할 때
  1. 적용할 환경의 `application-<프로필>.properties`에 라우트 4줄을 더합니다. 번호는 마지막 번호 다음입니다 (모양은 [configuration.md](configuration.md) 5절).
  2. `DevRouteConfigTest`의 서비스 목록과 개수, [configuration.md](configuration.md) 5절의 목록을 고칩니다.
     이 테스트는 `dev` 설정만 검사합니다 → `test`, `prod`에 더한 라우트는 직접 확인합니다.
  3. 테스트를 돌리고, 커밋할 설정 파일에 서명 키와 `jwt.web-session.secret` 값이 들어 있는지 본 뒤 SVN에 커밋합니다. 비어 있으면 새 파드가 기동하지 않습니다.
  4. 배포된 뒤 `GET /app/<서비스>/metrics/health/readiness`가 200인지 봅니다 (3절).
- `tagw.apis`에 라우트를 넣은 뒤에는 새 서비스를 DB에도 넣습니다 (2-2절).

### 2-2. 라우트를 설정 파일에서 DB로 옮기기

개발 서버는 아직 1단계 전입니다. 바꾸는 값은 `application-dev.properties`의 `gateway.route.source` 한 줄입니다 (뜻 = [configuration.md](configuration.md) 5절).

| 단계 | 할 일 | 하는 사람 | 다음으로 가는 조건 | 되돌리기 |
|---|---|---|---|---|
| 0 | 게이트웨이 파드에 `DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`가 있는지, 배포 방식(`Recreate`인지)과 startup 검사 설정을 확인 | 개발, 인프라 | 다섯 값이 있음 | — |
| 1 | 이 줄 없이(기본값 `properties`) 배포 | 개발 | 지금과 같게 동작 | 이전 리비전 |
| 2 | `tagw.apis`에 서비스 단위 30행을 넣음 (`docs/proposals/api_gateway_route_rows_draft.sql`) | 개발 | `COMMIT`한 뒤 활성 행 30개 (초안은 `COMMIT`이 주석이라 따로 실행함) | `cancel_yn = 'Y'` |
| 3 | `gateway.route.source=compare`로 배포 | 개발 | 로그에 `라우트 비교 완료 count=30 설정 파일과 같음` | `properties`로 고쳐 배포 |
| 4 | 사용이 적은 시간에 `gateway.route.source=database`로 배포 | 개발 | 아래 확인을 모두 통과 | `properties`로 고쳐 배포 |
| 5 | 안정된 뒤 설정 파일의 라우트를 지움 | 개발 | 라우트를 등록하는 API가 있음 | 이전 리비전 |

- 3단계는 요청을 설정 파일의 라우트로 처리하므로, DB 접속이나 행이 틀려도 서비스에 영향이 없습니다. 틀리면 5초마다 `라우트 비교 실패` 로그에 이유가 나옵니다. DB를 고치면 재시작하지 않아도 다시 비교합니다.
- 4단계 확인: readiness 200, 로그에 `라우트 적재 완료 count=30`이 있고 `라우트 신호 구독 실패`가 없음, 지표 `spring_cloud_gateway_routes_count` = 30, 서비스 30개의 `/app/<서비스>/metrics/health/readiness` 200, SDK 로그인, 조회 1건, 없는 경로 404 `1003`, 토큰 없음 401, 웹소켓 연결
- 4단계부터는 게이트웨이를 다시 띄울 때 DB가 살아 있어야 합니다. 되돌리는 배포도 파드가 다시 뜨는 동안은 끊깁니다.
- 5단계 전에 서비스를 새로 연결하면 설정 파일과 DB에 모두 넣습니다. 한쪽만 넣으면 되돌릴 때 그 서비스가 404가 됩니다.
- DB에 직접 넣거나 고친 행은 다시 시작하지 않아도 30초 안에 모든 게이트웨이에 반영됩니다 (ADR-040). 관리 API로 바꾸는 방법은 2-4절에 있습니다.

### 2-3. 공통 라이브러리(starter)의 응답 형식이 바뀔 때

- 게이트웨이는 starter를 쓰지 않고 같은 형식을 직접 만듭니다 (ADR-004). starter가 바뀌어도 자동으로 따라가지 않습니다.
- 하위 서비스의 응답은 그대로 전달하므로 고칠 것이 없습니다. 게이트웨이가 직접 만드는 응답(401, 404, 503, 504, 로그인)과 하위로 보내는 헤더만 맞춥니다.
- 하는 때: 게이트웨이를 배포하기 전, starter가 바뀌었다는 소식을 들었을 때

| starter 파일 | 게이트웨이 파일 | 맞출 것 |
|---|---|---|
| `web/ApiResponse` | `web/ApiResponse` | 칸 이름 `status`, `content`와 값 `success`, `error` |
| `exception/ErrorDto` | `exception/ErrorDto` | 칸 이름 `errorCode`, `errorMessage`, `extraMessage` |
| `exception/DomainException` | `exception/DomainException` | `extraMessage`의 `문구 - 추가 정보` 모양 |
| `exception/ErrorInfo` | `exception/ErrorInfo` | `0001`, `0003`, `9999`의 문구와 HTTP 상태. 나머지 starter 코드는 옮기지 않음 |
| `exception/RestErrorHandler` | `exception/GatewayErrorWebExceptionHandler` | 예외마다 돌려주는 코드와 상태 |
| `base/ScrollRequestDto`, `base/ScrollPagingResponseDto` | `base`의 같은 이름 | 칸 이름 `page_size`, `total_elements`, `has_next` |
| `web/QueryStringArgumentResolver` | `web/QueryStringArgumentResolver` | 질의를 나누고 디코드하는 규칙, 오류 문구 |
| `interceptor/WebInterceptor` | `JwtAuthenticationFilter`, `TraceIdFilter` | 헤더 이름 `trace_id`, `user_id`, `entity_id`, `portfolio_id`, `employee_number` |
| `logback-spring.xml` | `logback-spring.xml` | 로그 한 줄 형식 |

1. `tradegene-starter/src/main` 폴더에서, 마지막으로 비교한 리비전 뒤에 위 파일이 바뀌었는지 봅니다. 바뀐 것이 없으면 5번으로 갑니다.

   ```powershell
   svn diff -r 17649:HEAD java/com/tradegene/web java/com/tradegene/base java/com/tradegene/exception java/com/tradegene/interceptor/WebInterceptor.java resources/logback-spring.xml
   ```

2. 칸 이름이나 헤더 이름이 바뀌었으면 화면과 SDK도 함께 바뀌는지 확인하고, 배포 시점을 starter와 맞춥니다. 게이트웨이만 다르면 화면이 오류 내용을 읽지 못하거나 하위 서비스가 사용자를 알 수 없습니다.
3. 게이트웨이 파일을 고치고 테스트를 새 형식에 맞춰 돌립니다: `GatewayErrorResponseTest`, `UserLoginTest`, `CommonJwtAuthenticationTest`, `TraceIdTest`, `LogFormatTest`, `ApiScrollTest`, `QueryStringArgumentResolverTest`, 마지막에 전체 테스트.
4. [api.md](api.md)의 오류 표와 [architecture.md](architecture.md) 3절을 고치고 배포합니다.
5. 아래의 비교한 리비전과 위 명령의 번호를 고칩니다. 다음에는 그 리비전부터 비교합니다.

- 마지막으로 비교한 리비전: r17649 (2026-12-24). 형식은 모두 같습니다.
- 일부러 다르게 둔 것
  - 허용하지 않은 메서드: starter는 500 `9999`, 게이트웨이는 405 `1009` (ADR-017)
  - CORS: starter는 모든 화면 주소를 허용하고, 게이트웨이는 설정에 적은 주소만 허용 (ADR-038)
  - 질의의 잘못된 `%` 표기: starter는 400 `0003`, 게이트웨이는 본문 없는 400 (서버가 주소를 읽다가 먼저 거절함)

### 2-4. 관리 API로 라우트 바꾸기

아직 어느 환경에서도 켜지 않았습니다 (`gateway.admin.enabled`, [configuration.md](configuration.md) 4절). 관리자 역할 확인(P4-9)이 된 뒤에 켭니다. 아래 표의 응답과 저장 상태, 조회 SQL은 로컬에서 임시 PostgreSQL로 확인했고, 서버에서는 미확인입니다.

- 등록, 수정, 취소 요청의 모양은 [api.md](api.md) "관리 API"에 있습니다. 200이면 바로 적용된 것이라 다시 시작하지 않습니다 (`gateway.route.source=database`일 때).
- 저장 응답을 받기 전에 부르는 쪽이 연결을 끊으면 저장만 되고 바로 반영되지 않을 수 있습니다. 30초 주기 재적재가 반영합니다.
- 다른 인스턴스에는 보통 1초 안에, Redis 신호를 놓치면 30초 안에 반영됩니다. 적재가 늦어져도 DB가 정상이면 60초를 넘지 않습니다 (ADR-040).
- 저장 응답은 보통 1초 안에 옵니다. DB가 느리면 저장 20초, 신호 1초, 앞 적재와 자기 적재 각 15초를 더해 최대 약 51초까지 걸릴 수 있습니다 (제한 시간을 더한 값, 재지 않음).

| 받은 응답 | 지금 상태 | 할 일 |
|---|---|---|
| 503 `1008` `저장했으나 라우트에 반영하지 못함` | DB에는 저장됐고, 게이트웨이는 이전 라우트로 계속 전달함. 취소한 라우트도 아직 열려 있음 | 같은 요청을 다시 보내지 않음. 로그의 `라우트 적재 실패, 이전 목록 유지` 줄에서 이유를 봄 (`trace_id`가 없어 시각으로 찾음). DB 오류면 DB가 돌아온 뒤, `잘못된 행`이면 적힌 `id`의 행을 고친 뒤, 보통 30초 안에 스스로 반영됨. DB가 정상인데 1분이 지나도 반영되지 않으면 6-2절을 봄 |
| 500 `9999` (목록 조회) | 저장과 관계없음 | `page_size`가 음수면 고쳐서 다시 조회함. 아니면 DB가 돌아온 뒤 다시 조회함 |
| 500 `9999` (등록, 수정, 취소) | 저장됐는지 알 수 없음. 저장 도중 DB가 멎으면 20초 뒤에 이 응답이 옴 | DB가 돌아온 뒤 아래 SQL로 그 행을 찾음. 저장돼 있지 않으면 다시 보냄. 저장돼 있으면 보통 30초 안에 스스로 반영됨. DB가 정상인데 1분이 지나도 반영되지 않으면 6-2절을 봄 |
| 400 `0002` | 저장되지 않음 | `extraMessage`의 이유와 값을 보고 요청을 고침. 겹친 행은 아래 SQL로 찾음. 식별자가 겹쳤으면 다른 서비스의 행일 수 있어 조건을 `api_identification`으로 바꿈. 서비스 이름으로 나오지 않으면 `request_path`로 바꿈 (SQL로 직접 넣어 `service_name`이 틀린 행) |

- 바꾼 사람을 찾을 때는 아래 SQL을 씁니다. 취소한 행도 나옵니다.

  ```sql
  SELECT id, api_identification, http_method, request_path, cancel_yn,
         created_by, created_at, last_modified_by, last_modified_at
  FROM tagw.apis
  WHERE service_name = 'bond-order'
  ORDER BY last_modified_at DESC;
  ```

  - 행마다 등록한 사람과 마지막으로 바꾼 사람만 남습니다. 그 사이에 누가 무엇을 바꿨는지는 표로 알 수 없습니다. 접근 로그에서 `uri=/api/api/`로 찾으면 언제 어느 `userId`가 불렀는지는 나오지만 바꾼 내용은 남지 않습니다.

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
- 확인함 (2026-12-24): 개발 서버에서 로그인한 토큰으로 서비스 28개의 readiness가 모두 200, 토큰 없는 요청은 401 `1001`, 등록되지 않은 경로는 404 `1003`. 그 뒤에 더한 `websocket`, `krx-bond-market-data-socket`은 서버 미확인
- 기존 화면 주소의 `/app/api-gateway/...`는 게이트웨이로 가지 않음 (307 → `/sign-in`, 화면(web)이 받음)
- PowerShell에서는 `curl` 대신 `curl.exe`를 씁니다. 화면을 공유할 때는 주소의 IP를 가립니다.
- 기존 배포 템플릿의 검사 설정 (rule-query 기준, 게이트웨이 템플릿도 같게 요청)

| 검사 | 경로 | 시작 대기 | 주기 | 실패 허용 |
|---|---|---|---|---|
| startup | readiness | 20초 | 10초 | 10회 |
| readiness | readiness | 5초 | 5초 | 10회 |
| liveness | liveness | 30초 | 15초 | 3회 |

- Grafana에서 `application="api-gateway"`로 지표가 들어오는지 봅니다 (Prometheus는 파드 어노테이션으로 수집 대상을 찾음). 라우트별로 보는 법은 5-2절에 있습니다.

## 4. 전환과 되돌리기

- 전환은 화면과 프로그램이 부르는 주소를 게이트웨이로 바꾸는 일입니다. 직접 경로는 게이트웨이를 거치지 않는 기존 경로입니다.
- 4-1절부터 4-3절까지는 실제로 해 본 절차가 아닙니다 (서버 미확인).

| 시점 | 게이트웨이가 멈추면 |
|---|---|
| 전환 전 | 화면과 프로그램이 게이트웨이를 거치지 않으므로 기존 서비스에 영향이 없음 |
| 전환 후 | 요청이 모두 실패함. 직접 경로를 열고 프로그램의 주소를 이전 값으로 되돌려야 함 (4-3절) |

- 운영은 게이트웨이, 화면, SDK, Excel Add-in, 앞단 경로를 한 번에 바꿉니다. 개발 서버에서는 직접 경로를 닫지 않습니다.
- 아래의 `/app/<서비스>/...`는 게이트웨이 주소 뒤에 붙는 경로입니다. 화면 주소의 `/app/api-gateway`로 게이트웨이를 연결한 환경에서는 그 뒤에 붙습니다 (`/app/api-gateway/app/<서비스>/...`).

### 4-1. 전환 전 확인

- 운영: 미결을 포함해 모두 체크하기 전에는 전환을 시작하지 않습니다.
- 개발 서버: 직접 경로를 닫지 않으므로 설정 파일 항목, 화면 쿠키, 바꾸기 전의 값만 확인합니다.

적용할 환경의 `application-<프로필>.properties` ([configuration.md](configuration.md) 2-3절, 5절)

- [ ] 서비스 라우트가 있습니다. 지금은 `application-dev.properties`에만 있고 `test`, `prod`에는 없습니다 → 그대로 배포하면 모든 업무 요청이 404 `1003`입니다.
- [ ] `gateway.login.enabled=true`가 있습니다. 기본값은 꺼짐이라 SDK 로그인이 404가 됩니다.
- [ ] 서명 키 3개, `jwt.auth.issuer`, `jwt.web-session.secret`이 있습니다. 하나라도 없거나 비어 있으면 기동하지 않습니다. `jwt.web-session.secret`은 화면의 `NEXTAUTH_SECRET`과 같은 값이어야 합니다.
- [ ] `gateway.cors.allowed-origins`에 화면 주소가 있습니다. `test`, `prod`는 비어 있습니다 → 그대로 배포하면 다른 주소의 화면에서 온 요청이 모두 403입니다. 앞단이 HTTPS를 처리하면 화면과 게이트웨이의 주소가 같아도 적습니다 (ADR-038).

화면과 프로그램

- [ ] 화면이 보내는 쿠키 목록을 확인했습니다. 값에 쉼표가 있거나 따옴표로 감싼 쿠키는 하위 서비스에 다르게 전달됩니다 ([authentication.md](authentication.md) 3절).
- [ ] Excel Add-in이 게이트웨이에 연결된 버전입니다. 연결하기 전에 직접 경로를 닫으면 Excel Add-in을 쓸 수 없습니다 (ADR-037).
- [ ] SSO를 쓰는 고객사이면, SSO로 로그인한 화면의 요청이 게이트웨이를 통과합니다. 지금까지는 로그인 아이디와 비밀번호로 로그인하는 화면만 대상으로 했고, SSO 로그인은 미확인입니다 (ADR-035).
- [ ] SSO를 쓰는 고객사이면, SDK와 Excel Add-in 사용자가 로그인 아이디와 비밀번호로도 로그인할 수 있습니다. 할 수 없으면 API 키가 필요합니다 (ADR-037).

고객사 환경

- [ ] 고객사의 주소, HTTPS, 인증서를 확인했습니다.
- [ ] 게이트웨이만 이전 버전으로 되돌리는 방법을 정했습니다 (4-4절).
- [ ] 바꾸기 전의 값을 적어 두었습니다: 게이트웨이의 SVN 리비전과 이미지 digest(이미지마다 다른 고유 값), 화면의 주소 변수, SDK와 Excel Add-in 버전, 앞단 경로 설정. 되돌릴 때 씁니다. 이미지 태그는 항상 `latest`라 태그만으로는 이전 이미지를 찾을 수 없습니다.

미결 (L-2, 2027-01-05에 정함)

- [ ] 정지한 사용자를 막는 방법. 지금은 계정을 정지해도 이미 받은 토큰과 웹 세션이 만료될 때까지 통과합니다.
- [ ] SSO 로그인 전에 부르는 auth 경로를 여는 방법. 지금은 게이트웨이의 모든 라우트가 인증을 요구합니다.
- [ ] 앞단의 시간 제한. 게이트웨이의 제한은 130초입니다 (ADR-034).

### 4-2. 전환 순서

"다음으로 가는 조건"을 채우지 못하면 다음 순서로 가지 않습니다. 화면의 주소를 바꾼 뒤(4번부터)라면 4-3절에 따라 되돌립니다.

| 순서 | 할 일 | 하는 사람 | 다음으로 가는 조건 |
|---|---|---|---|
| 1 | 거래가 없는 시간을 정하고 사용자에게 알림 | 업무, 개발 | 시간 합의 |
| 2 | 게이트웨이를 배포함 | 인프라, 개발 | `/metrics/health/readiness`가 200 (3절) |
| 3 | 앞단에 게이트웨이 경로를 추가함. 직접 경로는 그대로 둠 | 인프라 | 토큰 없이 `/app/<서비스>/...`를 부르면 401 `1001`, 로그인한 토큰으로 `/app/<서비스>/metrics/health/readiness`를 부르면 200 |
| 4 | 화면의 주소 값을 게이트웨이로 바꾸고 다시 띄움 (바꿀 변수: 작성 예정, P3-7) | 화면 담당, 인프라 | 브라우저 개발자 도구에서 요청 주소가 게이트웨이임 |
| 5 | SDK와 Excel Add-in을 새 버전과 새 주소로 바꿈 (방법: 작성 예정, SDK는 P6-4, Excel Add-in은 게이트웨이에 연결할 때) | 각 담당 | 로그인 성공 |
| 6 | 로그인, 조회, 웹소켓, 주문 순서로 확인함. 주문은 업무 담당이 정한 1건 (웹소켓 확인 방법: 작성 예정, P3-7) | 개발, 업무 | 하위 서비스에 저장된 사용자가 로그인한 사용자와 같고, 주문이 1건만 저장됨 |
| 7 | 직접 경로를 닫음 (운영만) | 인프라 | 직접 경로로는 불러지지 않고, 6번을 다시 해도 정상 |
| 8 | 접근 로그를 지켜봄 (5-1절) | 개발 | 정상 사용자의 401, 403과 503, 504가 없음. 10시간이 지나 만료된 401(`reason=TOKEN_EXPIRED`)은 정상 (라우트별 건수는 5-2절. 숫자 기준: 작성 예정, P6-1) |

- 직접 경로를 맨 마지막에 닫는 이유: 7번 전까지는 프로그램의 주소만 이전 값으로 바꾸면 되돌릴 수 있습니다.

### 4-3. 전환한 뒤 문제가 생겼을 때

먼저 무엇을 되돌릴지 고릅니다.

| 증상 | 할 일 |
|---|---|
| 게이트웨이를 새로 배포한 직후부터 문제가 생김. 그 전 버전은 정상이었음 | 게이트웨이만 이전 버전으로 되돌림 (4-4절) |
| 서비스 하나만 503 `1005`나 504 `1006` | 되돌리지 않음. 그 하위 서비스의 상태를 확인 (5절) |
| 게이트웨이가 뜨지 않고, 이전 버전으로도 해결되지 않음 | 아래 순서로 주소까지 되돌림 |
| 정상 사용자가 계속 401이나 403을 받고, 5절 표의 조치로 해결되지 않음 | 아래 순서로 주소까지 되돌림 |
| 저장된 사용자가 로그인한 사용자와 다름, 주문이 2건 저장됨 | 바로 주문을 멈추고 아래 순서로 주소까지 되돌림 |

기존 주소로 되돌리는 순서

1. 사용자에게 새 주문을 멈추고, 응답을 받지 못한 주문도 다시 보내지 말라고 알립니다 (업무).
2. 저장된 사용자가 다르거나 주문이 2건 저장된 경우에는 앞단에서 게이트웨이 경로를 막습니다. 주소를 아직 바꾸지 않은 프로그램이 게이트웨이로 계속 주문할 수 있기 때문입니다 (인프라).
3. 직접 경로를 닫았다면 다시 엽니다. 기존 주소로 하위 서비스가 응답하는지 확인합니다 (인프라).
4. 화면의 주소 값을 이전 값으로 바꾸고 다시 띄웁니다 (화면 담당, 인프라).
5. SDK와 Excel Add-in을 이전 버전과 이전 주소로 바꿉니다 (각 담당).
6. 로그인, 조회, 웹소켓을 확인합니다 (개발, 업무).
7. 주문을 확인합니다 (업무, 개발).
   - 응답을 받지 못한 주문: 주문 상태를 조회합니다. 게이트웨이가 130초에 포기한 요청도 하위 서비스는 계속 처리할 수 있습니다 (ADR-034) → 한 번 조회해서 없다고 처리되지 않은 것으로 보지 않습니다.
   - 저장된 사용자가 다르거나 주문이 2건 저장된 경우: 문제가 시작된 때부터 저장된 주문을 모두 대조하고, 업무 담당이 정정합니다. 응답이 정상이었던 주문도 봅니다.
8. 확인이 끝나면 주문을 다시 시작합니다 (업무).
9. 게이트웨이는 원인을 찾을 때까지 끄지 않고, 접근 로그와 ERROR 로그를 보관합니다 (개발).

- 3번을 4번보다 먼저 하는 이유: 직접 경로가 닫힌 채로 주소를 되돌리면 모든 요청이 실패합니다.
- 주문 확인이 7번인 이유: 게이트웨이가 멈췄고 직접 경로도 닫혀 있으면, 주소를 되돌리기 전에는 화면에서 주문을 조회할 수 없습니다.
- 개발 서버는 직접 경로가 열려 있으므로 3번을 건너뜁니다. 게이트웨이를 전용 주소로 부르므로 2번처럼 앞단에서 막을 수 없습니다 → 접근 로그와 ERROR 로그를 먼저 보관하고, 인프라에 게이트웨이를 멈춰 달라고 요청합니다.
- 되돌리면 기존 구조로 돌아가므로 게이트웨이의 신원 확인과 접근 로그도 적용되지 않습니다.

### 4-4. 게이트웨이만 이전 버전으로 되돌리기

개발 서버

1. 직전 정상 리비전으로 되돌리는 SVN 커밋을 합니다 (되돌림 커밋도 자동 배포됨).
2. 급하면 인프라에 직전 이미지·배포로 되돌려 달라고 요청합니다 (개발 쪽은 kubectl·helm을 쓰지 않음). 적어 둔 이미지 digest를 함께 알려 줍니다.

운영: 작성 예정 (고객사에 적용할 때, 배포 방법을 확인한 뒤). 정해지기 전에는 전환하지 않습니다.

## 5. 자주 나는 문제

| 증상 | 원인 | 조치 |
|---|---|---|
| Jenkins `Modify starter` 단계에서 실패 | 기존 모듈 `Jenkinsfile`을 그대로 복사함. 게이트웨이는 `tradegene-starter`를 쓰지 않아 `build.gradle`에 바꿀 경로가 없음 | 게이트웨이 `Jenkinsfile`에는 그 단계가 없음. 다시 복사하지 않음 |
| 이미지 빌드에서 jar를 찾지 못함 | `Dockerfile`의 jar 이름이 `build/libs/api_gateway-1.0.0.jar`와 다름 | `settings.gradle` 이름·`build.gradle` 버전을 바꾸면 `Dockerfile`도 같이 고침 |
| 파드가 `Pending`에 머묾 | 기존 배포 템플릿은 같은 앱 파드를 한 노드에 두 개 이상 두지 않음 (Pod Anti-Affinity, 필수 조건) → 복제 수가 노드 수보다 많음 | 복제 수를 줄이거나 노드를 늘리도록 인프라에 요청 |
| 하위 서비스 호출 실패 (`http://<서비스명>:8000`) | 게이트웨이가 기존 MSA와 다른 namespace에 설치됨 | 같은 namespace로 설치를 요청 |
| 서버 로그에 경고가 안 보임 | 환경 변수 `LOG_LEVEL`이 `ERROR`임 ([configuration.md](configuration.md) 2-1절) | 정상. 4xx 거절은 접근 로그로 봄 |
| 기동 실패, 로그에 `jwt.common.secret 설정이 없거나 비어 있음` 또는 `… 최소 길이(64바이트)보다 짧음` | `application-<프로필>.properties`의 `jwt.common.secret` 값이 없거나 짧음 | common 모듈의 같은 프로필 `jwt.secret` 값을 넣고 다시 커밋 ([configuration.md](configuration.md) 2-3절) |
| 모든 요청이 401 `1001` | 게이트웨이 키가 common 키와 다름 (한쪽만 키를 바꿈) 또는 토큰 없이 호출 | 키 교체 절차(아래) 확인, 요청에 Bearer 또는 `test_token` 쿠키가 있는지 확인 |
| 기동 실패, 로그에 `jwt.gateway.secret` | 프로필 설정 파일에 게이트웨이 키가 없거나 48바이트 미만 | 새 무작위 값을 넣고 다시 커밋 ([configuration.md](configuration.md) 2-3절) |
| 기동 실패, 로그에 `jwt.web-session.secret` | 프로필 설정 파일에 웹 세션 키가 비어 있음 | 화면의 같은 환경 `NEXTAUTH_SECRET` 값을 넣고 다시 커밋 ([configuration.md](configuration.md) 2-3절) |
| 기동 실패, 로그에 `gateway.cors.allowed-origins` | 줄이 없거나 주소 모양이 아님 (`*`, 끝의 `/`, 경로) | `http://호스트:포트` 모양으로 고침 |
| 기동 실패, 로그에 `gateway.database.url`, `gateway.database.username`, `gateway.database.password` | 파드에 `DB_URL`, `DB_USER`, `DB_PASSWORD` 중 하나가 없거나 `DB_URL` 모양이 다름 (`?` 뒤 파라미터가 있으면 거절) | 다른 서비스와 같은 값이 들어 있는지 인프라에 확인 ([configuration.md](configuration.md) 2-1절) |
| 기동 실패, 로그에 `Redis 설정 spring.data.redis.…의 값을 읽지 못함` | 값의 모양이 틀림. 쿠버네티스에 `redis`라는 서비스가 있으면 `REDIS_PORT`에 `tcp://`로 시작하는 값이 들어갈 수 있음 | 파드의 `REDIS_PORT`를 숫자만으로 넣도록 인프라에 요청. 값은 주소일 수 있어 로그에 남기지 않음 |
| 화면 요청이 모두 403, 접근 로그의 `errorCode=-` | 화면 주소가 `gateway.cors.allowed-origins`에 없음 | 브라우저의 `Origin` 값과 프로토콜, 포트까지 같은지 비교 |
| 화면 요청이 모두 401, `reason=SIGNATURE_INVALID` | 웹 세션 키가 화면과 다름 (한쪽만 바꿈) | 두 값을 맞춤 |
| 웹소켓이 연결되자마자 끊김 | 하위 `websocket` 서비스가 꺼져 있음 | 하위 서비스 상태 확인 |
| 로그인이 503 `1005` | common에 연결하지 못함, common 오류, 또는 `jwt.common.secret`이 common과 다름 | 로그의 `common 로그인 호출 실패` 줄을 봄. 그 줄이 없으면 common 토큰 확인 실패 → 키 비교 |
| 로그인이 401 `1001` | 없는 로그인 아이디, 비밀번호 오류, 5회 초과로 잠김, 사용 정지 | 화면에서 로그인되는지 확인. 반복해서 시도하지 않음 (5회면 잠김) |
| 503 `1005` (라우트) | 하위 서비스가 떠 있지 않거나 이름, 포트, namespace가 다름 | 하위 서비스 상태 확인 |
| 라우트 요청이 모두 503 `1008`, readiness 503 | 라우트를 DB에서 가져오는 설정인데 아직 적재하지 못함 | 로그의 `라우트 적재 실패` 줄에서 이유를 봄. DB 오류면 DB를, `잘못된 행`이면 적힌 `id`의 행을 고침 ([api.md](api.md) DB 표의 규칙). 5초마다 다시 하므로 재시작하지 않음. 급하면 `gateway.route.source=properties`로 되돌림 (2-2절) |
| 관리 API가 503 `1008`이나 500 `9999` | 저장은 됐으나 라우트에 반영하지 못함, 저장됐는지 알 수 없음, 또는 목록을 조회하지 못함 | 2-4절의 표 |
| 관리 API가 404 `1003` | `gateway.admin.enabled`가 `false`이거나 경로가 틀림 | 켜져 있어야 하는 환경인지 확인 ([configuration.md](configuration.md) 4절) |
| 기동 실패, 로그에 `gateway.route.source` | 값이 `properties`, `compare`, `database`가 아님 | 값을 고쳐 다시 커밋 |
| 504 `1006` (라우트) | 하위 서비스가 130초 안에 답하지 않음 | 하위 서비스는 요청을 계속 처리했을 수 있음 → 주문이면 주문 상태를 먼저 조회. 다시 보내지 않음 (ADR-034) |

### 5-1. trace_id로 요청 찾기

1. 응답 헤더 `trace_id` 값을 받습니다. 게이트웨이가 만든 오류 응답에도 있습니다.
2. Grafana의 Loki에서 `service_name`을 `api-gateway`로 고르고 그 값으로 검색합니다. 접근 로그 1줄이 나옵니다.
3. `route`로 어느 서비스로 갔는지 보고, 그 서비스의 로그에서 같은 값으로 검색합니다.

| 접근 로그 | 볼 곳 |
|---|---|
| `errorCode=1001` | `reason` 칸 ([authentication.md](authentication.md) 4절) |
| `errorCode=1005`, `1006`, `9999` | 같은 `trace_id`의 게이트웨이 ERROR 로그 |
| `errorCode=-`, `status`가 4xx나 5xx | 하위 서비스가 준 오류 → 하위 서비스 로그 |
| `end=aborted` | 응답을 보내던 중 시간 초과(`errorCode=1006`)이거나 하위 서비스가 끊음(`errorCode=-`). `trace_id`가 붙은 게이트웨이 ERROR 로그는 없음 → 하위 서비스 로그 |
| `end=cancel` | 클라이언트가 먼저 끊음 → 부르는 쪽의 시간 제한. `status=200`인데 요청이 `Connection: close`였으면 정상으로 받은 응답일 수도 있음 (게이트웨이가 바쁠 때, ADR-022). 로그인 본문을 보내다 끊으면 `클라이언트가 먼저 끊음` WARN 로그도 남음. 연결을 강제로 끊은 경우(RST)에는 `trace_id`가 없는 `Operator called default onErrorDropped` ERROR가 함께 나올 수 있지만 게이트웨이 고장이 아님 |

- `trace_id`를 모르면 `access method=`로 검색해 시각, `uri`, `userId`로 좁힙니다.
- 확인함 (2026-12-24): 개발 서버의 응답 헤더 `trace_id`로 Loki에서 게이트웨이 접근 로그가 요청마다 1줄 나옵니다. 하위 서비스 로그까지 이어지는지는 서버 미확인입니다 (P6-2, P6-4).
- 하위 서비스의 `LOG_LEVEL`이 `ERROR`이면 성공한 요청은 하위 서비스 로그에 없을 수 있습니다 ([configuration.md](configuration.md) 2-1절).

### 5-2. 라우트별 지표 보기

기존 Grafana의 Prometheus에서 `application="api-gateway"`로 조회합니다. 새 대시보드는 없습니다.

| 지표 (Prometheus 이름) | 재는 구간 | 태그 |
|---|---|---|
| `api_gateway_requests_seconds` | 요청 전체: 받은 때부터 응답을 다 보낼 때까지 | `route`, `status`, `errorCode`, `end` (뜻 = [architecture.md](architecture.md) 3-4절의 같은 칸) |
| `spring_cloud_gateway_requests_seconds` | 하위 서비스: 보낸 때부터 응답 헤더가 올 때까지 | `routeId`, `httpStatusCode`, `httpMethod` 등. 표준이 아닌 메서드는 `UNKNOWN` |

- 이름 뒤에 `_count`(건수), `_sum`(시간의 합, 초), `_bucket`(지연 구간별 누적 건수)을 붙여 씁니다.
- 요청 수와 오류 수는 `api_gateway_requests_seconds`로 봅니다. 하위 서비스 지표에는 인증 거절(401)과 시간 초과(504)가 없습니다.

| 볼 것 | 조회식 |
|---|---|
| 라우트별 초당 요청 수 | `sum by (route) (rate(api_gateway_requests_seconds_count{application="api-gateway"}[5m]))` |
| 라우트별 초당 오류 수 | `sum by (route, status, errorCode) (rate(api_gateway_requests_seconds_count{application="api-gateway", status=~"[45].."}[5m]))` |
| 응답 중 끊긴 요청 (상태는 200으로 남음) | `sum by (route) (rate(api_gateway_requests_seconds_count{application="api-gateway", end="aborted"}[5m]))` |
| 라우트별 95% 지연 (구간으로 어림한 값) | `histogram_quantile(0.95, sum by (le, route) (rate(api_gateway_requests_seconds_bucket{application="api-gateway"}[5m])))` |

늦은 쪽이 게이트웨이인지 하위 서비스인지는 두 지표의 평균을 빼서 봅니다. 양쪽 모두 2xx만 고릅니다.

```
# 요청 전체 평균(초) - 하위 서비스 평균(초) = 게이트웨이 시간
sum by (route) (rate(api_gateway_requests_seconds_sum{application="api-gateway", status=~"2..", end="complete"}[5m]))
  / sum by (route) (rate(api_gateway_requests_seconds_count{application="api-gateway", status=~"2..", end="complete"}[5m]))
- sum by (route) (label_replace(rate(spring_cloud_gateway_requests_seconds_sum{application="api-gateway", httpStatusCode=~"2.."}[5m]), "route", "$1", "routeId", "(.+)"))
  / sum by (route) (label_replace(rate(spring_cloud_gateway_requests_seconds_count{application="api-gateway", httpStatusCode=~"2.."}[5m]), "route", "$1", "routeId", "(.+)"))
```

- 이 값에는 응답 본문을 전달하는 시간도 들어갑니다. 본문이 큰 조회나 받는 쪽이 느린 요청은 게이트웨이가 느린 것처럼 보일 수 있습니다.
- 하위 서비스 쪽에는 응답 중 끊긴 요청도 들어 있어(끝난 방식을 나누는 태그가 없음), 끊긴 요청이 많은 라우트에서는 값이 어긋나거나 음수가 될 수 있습니다.
- `route="-"`는 라우트를 거치지 않은 요청입니다 (SDK 로그인, 없는 경로, CORS 거절, 실패한 `/metrics` 요청).
- 웹소켓 연결과 성공한 `/metrics` 요청은 `api_gateway_requests_seconds`에 넣지 않습니다. 웹소켓 연결이 열려 있던 시간은 접근 로그로 봅니다. 하위 서비스 지표에는 웹소켓 연결을 맺은 시간만 200으로 남고, 하위 서비스가 꺼져 있어도 200입니다.
- 요청이 한 번도 없던 라우트는 지표에 나오지 않습니다.
- API 단위로 등록한 서비스는 `route`가 `<서비스>.<api_identification>`으로 나뉩니다 (서비스 단위는 서비스 이름 그대로). 서비스별로 묶어 보려면 아래처럼 점 뒤를 뗍니다.

  ```
  sum by (service) (label_replace(rate(api_gateway_requests_seconds_count{application="api-gateway"}[5m]), "service", "$1", "route", "([^.]+).*"))
  ```
- 지표 이름과 태그는 로컬 테스트로 확인했습니다 (`RouteMetricsTest`). 조회식을 Grafana에서 돌려 보는 것은 서버 미확인입니다.

### 5-3. 키 바꾸기

- 게이트웨이 토큰을 모두 무효로 만들기: `jwt.gateway.secret`을 새 무작위 값으로 바꿔 배포합니다. 모든 SDK 사용자가 다시 로그인해야 합니다. 한 사람만 막는 기능은 없습니다.
- 웹 세션 키: 화면의 `NEXTAUTH_SECRET`과 게이트웨이의 `jwt.web-session.secret`을 함께 바꿔 배포합니다. 화면 사용자는 다시 로그인해야 합니다.
- 키 교체: common·auth·게이트웨이 세 모듈의 키 값을 함께 바꿔 배포합니다. 하나라도 어긋나면 그 발급처 토큰을 모두 거절합니다 (ADR-029).

## 6. 장애 대응

- 게이트웨이 장애: 전환 전이면 기존 서비스에 영향이 없습니다. 전환한 뒤면 4-3절대로 우회합니다.
- 하위 서비스 연결 실패와 시간 초과: 5절 표의 503, 504 줄
- DB 장애: 로그인, 조회, 주문 전달, 웹소켓에 영향이 없습니다. 요청을 처리할 때 DB를 읽지 않고, 준비 상태와 생존 검사에도 DB 연결을 넣지 않습니다.
  - `gateway.route.source`가 `properties`나 `compare`면 DB가 멈춘 상태에서 재시작해도 그대로 동작합니다.
  - `database`면 이미 뜬 게이트웨이는 메모리의 목록으로 계속 전달합니다. DB가 멈춘 상태에서 재시작하면 DB가 돌아올 때까지 라우트 요청이 503 `1008`이고 readiness가 DOWN입니다 → DB가 멈춘 동안에는 게이트웨이를 재시작하거나 배포하지 않습니다.
  - 관리 API는 DB가 멈춘 동안 500 `9999`로 답합니다. 할 일은 2-4절에 있습니다.
- Redis 장애: 전달, 로그인, 웹소켓에 영향이 없습니다. 관리 API로 바꾼 라우트가 다른 인스턴스에 늦게(보통 30초 안) 반영될 뿐입니다. 사용량 제한의 동작은 작성 예정입니다 (P4-7).
  - 보이는 것: 관리 API는 200이고 `라우트 신호 발행 실패` WARN 1줄(`trace_id` 포함), 지표 `api_gateway_route_signal_total{result="failure"}`. 기동할 때부터 없으면 `라우트 신호 구독 실패` 1줄
  - 할 일: 없음. Redis가 돌아오면 스스로 다시 구독하고 라우트를 한 번 다시 적재합니다. 연결이 끊기지 않고 응답만 멈췄던 경우에는 다시 구독하지 않으며, 30초 주기가 맞춥니다. 재시작하지 않습니다.
  - 연결이 끊긴 뒤 다시 맺지 못하면 `Redis 연결 실패` WARN 1줄, 다시 맺으면 `Redis 연결 회복` 1줄. 실패한 횟수는 지표 `api_gateway_redis_failure_total`의 `operation`(`connect`, `subscribe`)으로 봅니다.
  - 로그에는 오류 종류의 이름만 남기고 Redis 주소, 포트, 예외 문구는 남기지 않습니다. 주소는 파드의 `REDIS_HOST`, `REDIS_PORT`로 확인합니다. 연결과 구독은 요청과 관계없이 도는 일이라 `trace_id`가 비어 있습니다.
- API 정책을 바꾸는 방법: 작성 예정 (P4). 라우트를 바꾸는 방법은 2-4절에 있습니다.

### 6-1. 라우트 재적재가 계속 실패할 때

`gateway.route.source=database`일 때만 해당합니다. 이전 목록으로 계속 전달하므로 요청은 실패하지 않지만, 취소한 라우트도 계속 열려 있습니다.

- 경보 조건 (제안, Grafana에서는 서버 미확인): 한 인스턴스에서 적재 성공이 5분 동안 0번

  ```
  sum by (instance) (increase(api_gateway_route_reload_total{application="api-gateway", result="success"}[5m])) == 0
  ```

  - 한 번도 성공하지 못한 인스턴스는 이 식에 나오지 않습니다. 그때는 readiness가 DOWN입니다 (5절).
- 로그의 `라우트 적재 실패, 이전 목록 유지` 줄에서 이유를 봅니다. 30초마다 1줄씩 나옵니다.

| 상황 | 할 일 |
|---|---|
| `잘못된 행` | 적힌 `id`의 행을 고침 ([api.md](api.md) DB 표의 규칙). 30초 안에 반영됨 |
| 모든 인스턴스가 DB 오류 | DB부터 해결함. 게이트웨이를 다시 시작하지 않음 (다시 시작하면 적재할 때까지 503 `1008`) |
| 한 인스턴스만 DB 오류, 또는 DB가 돌아왔는데도 계속 실패함 | 6-2절의 제약에 해당하는지 보고, 맞으면 그 파드만 다시 시작함 |

- 첫 적재가 끝나지 않은 경우(5절의 503 `1008`)와 다릅니다. 그때는 5초마다 다시 하므로 재시작하지 않습니다.

### 6-2. 알려진 운영상 제약: DB가 돌아와도 회복하지 못하는 경우

해결되지 않은 제약입니다. 일부 DB 장애에서는 DB가 정상으로 돌아온 뒤에도 그 인스턴스의 관리 API와 라우트 재적재가 스스로 회복하지 못하고, **그 파드를 다시 시작해야** 합니다.

- 확인한 범위: 로컬 WSL에서 손으로 재현한 결과입니다. 개발 서버와 운영 환경에서는 검증하지 않았습니다 (ADR-040 6절).
- 원인: DB 연결 자리 5개를 답 없는 접속이 모두 차지하고 놓지 않습니다.

| DB 장애 | DB가 돌아온 뒤 |
|---|---|
| DB 호스트는 살아 있는데, 전에 맺은 접속에만 계속 답하지 않음 | 회복하지 못함. TCP keepalive로도 풀리지 않음 |
| 접속은 되고 답이 없던 DB 호스트가 재부팅되거나 바뀌었는데, 끊긴 것이 게이트웨이에 전해지지 않음 | keepalive가 실패할 때까지 회복하지 못함. 리눅스 기본값이면 약 2시간 11분 (끝까지 기다려 보지 않음. 파드의 실제 값은 미확인) |

그동안의 영향

- 전달, 로그인, 웹소켓: 이전 라우트 목록으로 계속됩니다.
- 관리 API: 500 `9999`로 실패합니다.
- 라우트 변경: 그 인스턴스에 반영되지 않습니다. **취소한 라우트도 그 인스턴스에서는 계속 열려 있습니다.**

찾는 방법 (제안, Grafana에서는 서버 미확인). 아래 두 가지가 한 인스턴스에서 함께 보이고, DB는 정상일 때입니다.

1. 적재 성공이 5분 동안 0번 (6-1절의 조회식)
2. 연결 5개가 모두 접속을 맺는 중. 쓰는 것도 쉬는 것도 없음

   ```
   sum by (instance) (r2dbc_pool_allocated_connections{application="api-gateway"}) == 5
     and sum by (instance) (r2dbc_pool_acquired_connections{application="api-gateway"}) == 0
     and sum by (instance) (r2dbc_pool_idle_connections{application="api-gateway"}) == 0
   ```

- DB가 아직 멈춰 있어도 같은 모양이 됩니다 → 지표만 보고 다시 시작하지 않습니다.
- readiness와 liveness는 200이라 쿠버네티스가 스스로 다시 시작하지 않습니다.

그 파드만 다시 시작하는 순서 (서버 미확인)

1. DB가 새 접속을 받는지 먼저 확인합니다. 다른 인스턴스의 적재 성공이 늘고 있거나, 다른 도구로 게이트웨이 계정이 접속되면 됩니다. **확인되지 않으면 다시 시작하지 않습니다.**
2. 위 조회식의 `instance`로 문제인 파드를 찾습니다.
3. 인프라에 그 파드 하나만 다시 시작해 달라고 요청합니다 (개발 쪽은 kubectl을 쓰지 않음). 전체 재배포를 요청하지 않습니다.
4. 새 파드의 readiness가 200이고 로그에 `라우트 적재 완료 count=`가 있는지 봅니다.
5. 관리 API 목록 조회가 200이고, 적재 성공이 30초마다 늘어나는지 봅니다.

- 인스턴스가 1대뿐이면 새 파드가 첫 적재를 끝낼 때까지 라우트 요청을 처리하지 못합니다 → 영향이 적은 때를 정해서 합니다.

이전 라우트 목록이 유지되는 조건

- 유지됨: 한 번이라도 적재에 성공한 프로세스가 떠 있는 동안. 기한은 없습니다.
- 없어짐: 파드가 다시 시작될 때. 목록은 메모리에만 있고 파일이나 Redis에 남기지 않습니다. 새 파드는 DB에서 읽을 때까지 라우트 요청에 503 `1008`로 답하고 readiness가 DOWN입니다.
- `gateway.route.source`가 `properties`나 `compare`면 설정 파일의 라우트를 쓰므로 해당하지 않습니다.
