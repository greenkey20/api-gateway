# 설정

- 값을 바꾸는 절차(배포·재기동)는 [runbook.md](runbook.md), 설계 배경은 [architecture.md](architecture.md)를 봅니다.
- 이 문서에는 비밀 값·IP를 적지 않습니다. 환경 변수 이름만 적습니다.

## 1. 설정 파일

- 프로필은 환경(로컬, dev, test, prod)마다 다른 설정 파일을 고르는 이름입니다. 예를 들어 프로필이 `dev`이면 `application.properties`를 읽은 뒤 `application-dev.properties`를 덧붙여 읽고, 같은 설정이 있으면 `dev` 값을 씁니다.

| 파일 | 쓰는 곳 | 선택 방법 |
|---|---|---|
| `application.properties` | 로컬 실행 (`bootRun`)·프로필 없이 기동 | 기본 |
| `application-dev.properties` | 회사 개발 서버 | `SPRING_PROFILES_ACTIVE=dev` |
| `application-test.properties` | 테스트 서버 | `SPRING_PROFILES_ACTIVE=test` |
| `application-prod.properties` | 운영 | `SPRING_PROFILES_ACTIVE=prod` |
| `logback-spring.xml` | 로그 형식 (모든 프로필 공통) | — |

- 네 `application*.properties`는 애플리케이션 이름·지표 경로·포트·CORS 헤더 중복 제거가 같고, `dev`·`test`·`prod`는 JWT 서명 키 줄(2-3절)이 더 있습니다. 키가 들어 있어 이 세 파일은 Git에 없고 SVN에만 있습니다.
- 테스트 코드(`src/test`)는 프로필 없이 `application.properties`와 `src/test/resources/config/application.properties`(테스트 전용 가짜 JWT 키)를 읽고, 필요한 값만 테스트 안에서 덮어씁니다 (예 `CorsTest`의 `@DynamicPropertySource`).

## 2. 환경 변수

### 2-1. 게이트웨이가 읽는 값

| 이름 | 뜻 | 없을 때 | 근거 |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | 설정 파일 선택 (`dev`·`test`·`prod`) | `application.properties`만 씀 | Spring Boot 기본 동작 |
| `LOG_LEVEL` | 루트 로그 레벨 | `INFO` | `logback-spring.xml` `root level="${LOG_LEVEL:-INFO}"` |

- 개발 서버 배포 템플릿은 `LOG_LEVEL=ERROR`를 넣습니다 (기존 MSA와 같음) → 서버에서는 WARN 이하가 보이지 않습니다. 4xx 거절은 접근 로그(작성 예정)로 봅니다.

### 2-2. 배포 템플릿이 넣지만 아직 읽지 않는 값

- 기존 MSA 배포 템플릿을 그대로 복사하면 아래 값이 함께 들어옵니다. 지금 게이트웨이 코드는 이 값을 읽지 않으므로 있어도 없어도 기동에 영향이 없습니다.

| 이름 | 쓰게 될 곳 |
|---|---|
| `DB_URL`·`DB_USER`·`DB_PASSWORD` | API 목록·권한·정책 저장 (R2DBC, 작성 예정) |
| `REDIS_HOST`·`REDIS_PORT` | 정책 변경 신호·사용량 제한 (작성 예정) |
| `KAFKA_SERVERS` | 쓰지 않음 (게이트웨이는 Kafka 미사용) |
| `SQL_LOG_LEVEL`·`KAFKA_LOG_LEVEL`·`IO_LOG_LEVEL` | 쓰지 않음 |

## 2-3. JWT 서명 키

- 기존 common·auth와 같이 환경 변수가 아니라 프로필 설정 파일 `application-<프로필>.properties`에 값으로 둡니다 (ADR-023·029).
- 발급처(common·auth)마다 설정 키를 따로 둡니다. 값이 같아도 나눠 둡니다.
- 기존 MSA와 이름이 다릅니다. common·auth는 각자 자기 키 1개만 읽어 `jwt.secret` 하나를 쓰고, 게이트웨이는 두 발급처 키를 함께 읽어 발급처별 이름을 씁니다. 값은 같은 프로필 파일에서 옮겨 씁니다.

  | 게이트웨이 설정 | 값을 가져오는 곳 |
  |---|---|
  | `jwt.common.secret` | common 같은 프로필 `application-<프로필>.properties`의 `jwt.secret` |
  | `jwt.auth.secret` | auth 같은 프로필 `application-<프로필>.properties`의 `jwt.secret` |
  | `jwt.auth.issuer` | auth 소스의 issuer 코드 상수 (`JwtProvider`). auth 설정의 `jwt.issuer` 줄은 어느 코드도 읽지 않고 값도 달라서 쓰지 않음 (ADR-031) |

- `=`와 `:`: `.properties`에서 둘 다 이름과 값을 나누는 기호로 뜻이 같습니다 (common·auth 파일은 `jwt.*` 줄만 `:`). 게이트웨이는 `=`를 씁니다. 값 끝 공백은 값에 들어가니 넣지 않습니다.
- 키를 바꿀 때는 common·auth·게이트웨이 세 모듈의 값을 함께 바꿔 배포해야 합니다. 하나라도 어긋나면 그 발급처 토큰을 모두 거절합니다.
- 설정 키·파일 (ADR-023 보완, ADR-029)

| 항목 | 값 |
|---|---|
| common 키 | `jwt.common.secret` = 키 문자열 (UTF-8 바이트를 HS512 키로 씀, common 발급과 같음) |
| auth 키 | `jwt.auth.secret` = 키 문자열 (UTF-8 바이트를 HS256 키로 씀, 32바이트 이상) |
| auth 발급처 이름 | `jwt.auth.issuer` = auth 토큰 `iss`와 비교할 값 (ADR-031) |
| 키 위치 | `src/main/resources/application-<프로필>.properties` (`dev`·`test`·`prod`)의 `jwt.common.secret=`·`jwt.auth.secret=`·`jwt.auth.issuer=` 줄 |
| 로컬 실행 | `application-local.properties`(Git·SVN 모두 제외)에 위 세 줄을 두고 `--spring.profiles.active=local`로 실행. 프로필 없이 실행하거나 한 줄이라도 없으면 기동 실패 |
| 테스트 | `src/test/resources/config/application.properties`의 가짜 키 (실제 키 아님, 프로필 설정 파일 없이도 테스트 통과) |
| 형상 관리 | 세 프로필 설정 파일은 Git 제외(`.gitignore`의 `application-dev*`·`application-test*`·`application-prod*.properties`), SVN에는 값을 넣어 올림 |

- 키·issuer가 없거나 비었거나, common 키가 64바이트(HS512 최소 길이)·auth 키가 32바이트(HS256 최소 길이) 미만이면 기동하지 않습니다. 오류 문구에는 설정 키 이름만 나오고 값·길이는 나오지 않습니다 ([runbook.md](runbook.md) 5절).

## 3. 고정 값

| 항목 | 값 | 위치 |
|---|---|---|
| 애플리케이션 이름 | `api-gateway` (지표 태그 `application`) | `spring.application.name` |
| 포트 | 8000 | `server.port` |
| 지표·헬스 기준 경로 | `/metrics` (노출 = `prometheus`·`health`만) | `management.endpoints.web.*` |
| 검사 경로 | `/metrics/health/readiness`·`/metrics/health/liveness` | `management.endpoint.health.probes.enabled=true` |
| 하위 CORS 헤더 중복 제거 | `Access-Control-Allow-Origin`·`Access-Control-Allow-Credentials`, 먼저 붙은 값(게이트웨이 값)만 남김 | `spring.cloud.gateway.server.webflux.default-filters[0]` |
| CORS 허용 값 | 모든 origin 패턴·GET·POST·모든 헤더·credentials | 코드 `CorsConfig` (설정 파일 아님) |

## 4. 정책 설정 값

- API별 사용량 제한·타임아웃·서킷 브레이커 값은 설정 파일이 아니라 관리 API로 DB에 저장합니다 (작성 예정, [api.md](api.md)).
