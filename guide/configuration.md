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

- 네 `application*.properties`는 애플리케이션 이름·지표 경로·포트·CORS 헤더 중복 제거가 같고, `dev`·`test`·`prod`는 JWT 서명 키와 웹 세션 키 줄(2-3절), 자기 환경의 허용 화면 주소(5절)가 더 있습니다. `dev`에는 서비스 라우트와 로그인 켜기(5절)도 있습니다. 키가 들어 있어 이 세 파일은 Git에 없고 SVN에만 있습니다.
- 테스트 코드(`src/test`)는 프로필 없이 `application.properties`와 `src/test/resources/config/application.properties`(테스트 전용 가짜 JWT 키)를 읽고, 필요한 값만 테스트 안에서 덮어씁니다 (예 `CorsTest`의 `@DynamicPropertySource`).

## 2. 환경 변수

### 2-1. 게이트웨이가 읽는 값

| 이름 | 뜻 | 없을 때 | 근거 |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | 설정 파일 선택 (`dev`·`test`·`prod`) | `application.properties`만 씀 | Spring Boot 기본 동작 |
| `LOG_LEVEL` | 루트 로그 레벨 | `INFO` | `logback-spring.xml` `root level="${LOG_LEVEL:-INFO}"` |
| `DB_URL` | PostgreSQL 주소. `jdbc:postgresql://<호스트>:<포트>/<DB>` 모양만 받음 | 기동 실패 | `application.properties` `gateway.database.url` |
| `DB_USER` | PostgreSQL 사용자 | 기동 실패 | `gateway.database.username` |
| `DB_PASSWORD` | PostgreSQL 비밀번호 | 기동 실패 | `gateway.database.password` |
| `REDIS_HOST`, `REDIS_PORT` | Redis 주소. 기존 서비스와 같은 이름 | dev, test, prod에서 기동 실패 (로컬 확인, 개발 서버 미검증) | `spring.data.redis.host`, `spring.data.redis.port`. 로컬 실행은 `localhost`, `6379` |

- DB 값 세 개는 기존 서비스와 같은 이름이고, 모든 프로필과 로컬 실행에서 필요합니다. 다른 값으로 대신하지 않습니다 (ADR-002).
- `DB_URL`에 `?` 뒤 파라미터, `%` 문자, 사용자 정보, 여러 호스트가 있거나 포트가 빠지면 기동하지 않습니다. 로그에는 설정 이름만 남습니다. 다만 `DB_URL`이나 `DB_USER` 값 안에 풀리지 않는 `${…}`가 있으면 Spring의 오류 문구에 그 값이 나올 수 있습니다. 비밀번호는 나오지 않습니다.
- DB 서버가 멈춰 있는 것은 기동에 영향이 없습니다. 연결은 처음 쓸 때 맺습니다. DB를 쓰는 요청은 관리 API뿐이고 기본은 꺼져 있습니다. 라우트를 DB에서 가져오는 설정이면 기동한 뒤 라우트 적재도 DB를 읽습니다 (5절).

- 기존 MSA의 배포 템플릿은 `LOG_LEVEL=ERROR`를 넣습니다. 개발 서버의 게이트웨이는 WARN과 INFO도 남깁니다 (2026-12-24 Loki에서 확인함). 게이트웨이의 배포 템플릿은 저장소에 없어, `LOG_LEVEL`이 빠졌는지 다른 값인지는 미확인입니다.
- 4xx 거절은 접근 로그로 봅니다. 접근 로그는 `LOG_LEVEL`과 상관없이 나옵니다 (`logback-spring.xml`의 `access-log`를 INFO로 고정).

### 2-2. 배포 템플릿이 넣지만 아직 읽지 않는 값

- 기존 MSA 배포 템플릿을 그대로 복사하면 아래 값이 함께 들어옵니다. 지금 게이트웨이 코드는 이 값을 읽지 않으므로 있어도 없어도 기동에 영향이 없습니다.

| 이름 | 쓰게 될 곳 |
|---|---|
| `KAFKA_SERVERS` | 쓰지 않음 (게이트웨이는 Kafka 미사용) |
| `SQL_LOG_LEVEL`·`KAFKA_LOG_LEVEL`·`IO_LOG_LEVEL` | 쓰지 않음 |

## 2-3. JWT 서명 키

- 기존 common·auth와 같이 환경 변수가 아니라 프로필 설정 파일 `application-<프로필>.properties`에 값으로 둡니다 (ADR-029).
- 발급처(common, auth, 게이트웨이)마다 설정 키를 따로 둡니다. common과 auth는 값이 같아도 나눠 둡니다.
- 기존 MSA와 이름이 다릅니다. common·auth는 각자 자기 키 1개만 읽어 `jwt.secret` 하나를 쓰고, 게이트웨이는 두 발급처 키를 함께 읽어 발급처별 이름을 씁니다. 값은 같은 프로필 파일에서 옮겨 씁니다.

  | 게이트웨이 설정 | 값을 가져오는 곳 |
  |---|---|
  | `jwt.common.secret` | common 같은 프로필 `application-<프로필>.properties`의 `jwt.secret` |
  | `jwt.auth.secret` | auth 같은 프로필 `application-<프로필>.properties`의 `jwt.secret` |
  | `jwt.auth.issuer` | auth 소스의 issuer 코드 상수 (`JwtProvider`). auth 설정의 `jwt.issuer` 줄은 어느 코드도 읽지 않고 값도 달라서 쓰지 않음 (ADR-031) |
  | `jwt.gateway.secret` | 가져오지 않음. 게이트웨이만 쓰는 무작위 값이고 프로필마다 다름 (ADR-033) |
  | `jwt.web-session.secret` | 화면(`tradegene-desktop/web`)의 같은 환경 `NEXTAUTH_SECRET` (ADR-035) |

- `=`와 `:`: `.properties`에서 둘 다 이름과 값을 나누는 기호로 뜻이 같습니다 (common·auth 파일은 `jwt.*` 줄만 `:`). 게이트웨이는 `=`를 씁니다. 값 끝 공백은 값에 들어가니 넣지 않습니다.
- `jwt.gateway.secret`은 게이트웨이만 바꿔 배포하면 됩니다. 이미 발급한 게이트웨이 토큰은 모두 무효가 되고 SDK는 다시 로그인해야 합니다.
- common, auth 키를 바꿀 때는 common·auth·게이트웨이 세 모듈의 값을 함께 바꿔 배포해야 합니다. 하나라도 어긋나면 그 발급처 토큰을 모두 거절합니다.
- 설정 키·파일 (ADR-029)

| 항목 | 값 |
|---|---|
| common 키 | `jwt.common.secret` = 키 문자열 (UTF-8 바이트를 HS512 키로 씀, common 발급과 같음) |
| auth 키 | `jwt.auth.secret` = 키 문자열 (UTF-8 바이트를 HS256 키로 씀, 32바이트 이상) |
| 게이트웨이 키 | `jwt.gateway.secret` = 키 문자열 (UTF-8 바이트를 HS384 키로 씀, 48바이트 이상) |
| 웹 세션 키 | `jwt.web-session.secret` = 화면의 `NEXTAUTH_SECRET`과 같은 문자열. 게이트웨이가 여기서 32바이트 키를 만듦 |
| auth 발급처 이름 | `jwt.auth.issuer` = auth 토큰 `iss`와 비교할 값 (ADR-031) |
| 키 위치 | `src/main/resources/application-<프로필>.properties` (`dev`·`test`·`prod`)의 `jwt.common.secret=`·`jwt.auth.secret=`·`jwt.auth.issuer=`·`jwt.gateway.secret=` 줄 |
| 로컬 실행 | `application-local.properties`(Git·SVN 모두 제외)에 위 네 줄과 `jwt.web-session.secret=`, `gateway.cors.allowed-origins=http://localhost:3000` 줄을 두고 `--spring.profiles.active=local`로 실행. 프로필 없이 실행하거나 한 줄이라도 없으면 기동 실패 |
| 테스트 | `src/test/resources/config/application.properties`의 가짜 키 (실제 키 아님, 프로필 설정 파일 없이도 테스트 통과) |
| 형상 관리 | 세 프로필 설정 파일은 Git 제외(`.gitignore`의 `application-dev*`·`application-test*`·`application-prod*.properties`), SVN에는 값을 넣어 올림 |

- 웹 세션 키를 포함해 키·issuer가 없거나 비었거나, common 키가 64바이트(HS512 최소 길이)·auth 키가 32바이트(HS256 최소 길이)·게이트웨이 키가 48바이트(HS384 최소 길이) 미만이면 기동하지 않습니다. 오류 문구에는 설정 키 이름만 나오고 서명 키의 값·길이는 나오지 않습니다 (issuer 값 안에 풀리지 않는 `${…}`가 있으면 issuer는 나올 수 있음) ([runbook.md](runbook.md) 5절).

## 3. 고정 값

| 항목 | 값 | 위치 |
|---|---|---|
| 애플리케이션 이름 | `api-gateway` (지표 태그 `application`) | `spring.application.name` |
| 포트 | 8000 | `server.port` |
| 지표·헬스 기준 경로 | `/metrics` (노출 = `prometheus`·`health`만) | `management.endpoints.web.*` |
| 라우트별 하위 서비스 지표 | 켬 (`spring.cloud.gateway.requests`) | `spring.cloud.gateway.server.webflux.metrics.enabled` |
| DB 저장소 호출 지표 | 끔. 첫 호출이 겹치면 이벤트 루프에서 잠금을 기다림 | `management.metrics.data.repository.autotime.enabled=false` |
| 지연 구간 | 0.1, 0.3, 1, 3, 10, 30, 130초. 두 지표가 같음. 마지막 값은 라우트 전체 시간 제한에 맞춤 → 제한을 바꾸면 같이 바꿈 | `management.metrics.distribution.slo.*` |
| 지표의 HTTP 메서드 이름 | 표준 메서드만 그대로 남기고 나머지는 `UNKNOWN` (이름마다 시계열이 늘지 않게 함. 묶기 전 이름은 게이트웨이 메모리에 조금씩 남음) | 코드 `MetricsConfig` (설정 파일 아님) |
| 검사 경로 | `/metrics/health/readiness`·`/metrics/health/liveness` | `management.endpoint.health.probes.enabled=true` |
| 하위 CORS 헤더 중복 제거 | `Access-Control-Allow-Origin`·`Access-Control-Allow-Credentials`, 먼저 붙은 값(게이트웨이 값)만 남김 | `spring.cloud.gateway.server.webflux.default-filters[0]` |
| 외부 `X-Forwarded-*` 헤더 | 믿지 않음 (`none`). 쿠버네티스에서는 기본값이 믿는 쪽이라 직접 끔 | `server.forward-headers-strategy` |
| 하위 요청 자동 재전송 | 끔 | 코드 `HttpClientConfig` (설정 파일 아님, ADR-032) |
| CORS 허용 값 | GET·POST·모든 헤더·credentials, 응답 헤더 `trace_id` 노출. 허용 화면 주소는 5절 | 코드 `CorsConfig` (설정 파일 아님) |

### 3-1. DB 연결

| 설정 | 값 | 뜻 |
|---|---|---|
| `gateway.database.pool.max-size` | `5` | 게이트웨이 1대가 맺는 최대 연결 수. 개발 DB를 다른 서비스와 함께 쓰므로 작게 둠 |
| `gateway.database.pool.max-acquire-time` | `3s` | 풀에서 연결을 얻을 때까지의 제한 시간. 두 번까지 시도하고 한 번에 절반(1.5초)씩 기다림 |
| `gateway.database.connect-timeout` | `3s` | DB 서버와 TCP 연결을 맺는 제한 시간. 연결된 뒤 로그인 응답을 기다리는 시간은 제한하지 않음 (아래) |
| `gateway.database.statement-timeout` | `5s` | SQL 한 문장의 실행 제한 시간 (DB가 중단함) |
| `management.health.r2dbc.enabled` | `false` | 헬스 상태에 DB를 넣지 않음. DB가 멈춰도 전달과 로그인은 됨 |
| `spring.sql.init.mode` | `never` | 기동할 때 SQL 파일을 실행하지 않음 |

- DB가 다시 시작되면 쉬고 있던 연결이 끊깁니다. 끊긴 연결이 1개면 바로 복구되고, 여러 개면 처음 한두 번의 호출이 실패한 뒤 복구됩니다.
- DB가 접속만 받고 응답하지 않으면 그 접속이 자리를 차지한 채 남습니다. 연결이 5개를 넘어 쌓이지 않게 하려는 것입니다 (ADR-040). 5자리가 다 차면 라우트 재적재와 관리 API는 실패하고, 전달은 이전 목록으로 계속됩니다.
- DB 연결에는 TCP keepalive(`SO_KEEPALIVE`)를 켭니다. 간격은 게이트웨이가 정하지 않고 파드의 운영체제 값을 따릅니다.
  - 리눅스 기본값: `tcp_keepalive_time` 7200초, `tcp_keepalive_intvl` 75초, `tcp_keepalive_probes` 9번 → 사라진 상대를 약 2시간 11분 뒤에 알아챔
  - 개발 서버와 운영 파드의 실제 값: 미확인. 파드 안에서 `cat /proc/sys/net/ipv4/tcp_keepalive_time`(`_intvl`, `_probes`도 같음)으로 봅니다.
  - DB 호스트가 살아 있고 PostgreSQL만 답하지 않는 경우는 간격을 줄여도 끊기지 않습니다 (ADR-040).
- 연결 수와 시간은 1 이상(시간은 1ms 이상)이어야 하고, 아니면 기동하지 않습니다.

### 3-2. Redis 연결과 라우트 재적재

라우트를 DB에서 가져올 때(`gateway.route.source=database`)만 Redis에 접속합니다. 라우트가 바뀌었다는 신호를 주고받는 데 씁니다.

| 설정 | 값 | 뜻 |
|---|---|---|
| 재적재 주기 | 30초 | 코드 `RouteSchedulerImpl` (설정 파일 아님). 신호를 놓쳐도 이 주기로 맞춤 |
| `gateway.route.reload-timeout` | `15s` | 적재 하나(조회, 검증, 교체)의 전체 제한 시간. `gateway.route.load-timeout`보다 길게 둠 |
| `gateway.route.signal-timeout` | `1s` | 신호를 보내는 전체 제한 시간. Redis 때문에 관리 API가 늦어지는 시간의 상한 |
| `spring.data.redis.timeout` | `500ms` | Redis 명령 하나의 제한 시간 |
| `spring.data.redis.connect-timeout` | `500ms` | Redis 접속 제한 시간 |
| `management.health.redis.enabled` | `false` | 헬스 상태에 Redis를 넣지 않음. Redis가 멈춰도 전달은 됨 |
| `management.metrics.enable.lettuce` | `false` | Redis 클라이언트의 명령 지표를 끔. 태그에 Redis 주소가 붙어 지표 응답에 나옴 |

- Redis 연결이 끊긴 동안의 명령은 기다리지 않고 바로 실패합니다 (코드 `RedisConfig`).
- Redis 클라이언트의 로그(`io.lettuce`)는 `logback-spring.xml`에서 끕니다. 그 로그에 Redis 주소가 나오기 때문입니다. DNS 조회 로그(`io.netty.resolver.dns`)도 같은 이유로 `LOG_LEVEL`이 DEBUG여도 남기지 않습니다. 연결 실패는 게이트웨이가 주소 없이 남깁니다 ([runbook.md](runbook.md) 6절).

## 4. 관리 API와 정책 설정 값

| 설정 | 기본값 | 뜻 |
|---|---|---|
| `gateway.admin.enabled` | `false` | 관리 API(`/api/api/...`, [api.md](api.md))를 열지 정함. 꺼져 있으면 404. 관리자 역할 확인(P4-9)이 되기 전에는 켜지 않음 |
| `gateway.admin.timeout` | `20s` | 관리 API가 저장이나 조회 한 번을 기다리는 시간. 3-1절의 SQL 제한 5초는 DB가 스스로 중단하는 값이라, DB가 답하지 않으면 이 제한으로 끊음. 넘기면 500 `9999`이고, 저장이었다면 저장됐는지 알 수 없음 |


- 모든 라우트에 같은 전체 시간 제한은 5절의 `gateway.route.timeout`입니다.
- API별 사용량 제한·타임아웃·서킷 브레이커 값은 설정 파일이 아니라 관리 API로 DB에 저장합니다 (미구현).

## 5. 라우트, 시간 제한, SDK 로그인

| 설정 | 기본값 | 뜻 |
|---|---|---|
| `gateway.route.source` | `properties` | 라우트 목록을 어디서 가져올지 (ADR-039, 아래 표). 다른 값이면 기동 실패 |
| `gateway.route.load-timeout` | `10s` | DB 목록을 한 번 읽는 제한 시간. 3-1절의 연결 얻기 3초와 SQL 5초를 더한 값보다 길게 둠 |
| `gateway.route.load-retry-interval` | `5s` | 기동한 뒤 첫 적재가 실패했을 때 다시 하기까지의 간격. 성공할 때까지 되풀이함 |
| `gateway.route.timeout` | `130s` | 라우트 요청 전체 시간: 인증 시작부터 응답 본문을 다 보낼 때까지 (ADR-034) |
| `spring.cloud.gateway.server.webflux.httpclient.connect-timeout` | `10000` (밀리초) | 하위 서비스와 연결을 맺는 시간 |
| `gateway.cors.allowed-origins` | 없음 (프로필 설정마다 적음) | 게이트웨이를 부를 수 있는 화면 주소. 쉼표 목록, 프로토콜과 포트까지 정확히 일치. 줄이 없거나 `*`, 경로가 든 값이면 기동 실패. 비워 두면 허용할 화면 없음 (ADR-038) |
| `server.max-http-request-header-size` | `32KB` | 요청 헤더 전체 크기 한도. 화면의 세션 쿠키가 기본값 8KB를 넘을 수 있어 올림 |
| `spring.cloud.gateway.server.webflux.httpclient.websocket.max-frame-payload-length` | `1048576` | 웹소켓 메시지 1개의 크기 한도 (1MB, 기본값 64KB) |
| `gateway.login.enabled` | `false` (`dev`만 `true`) | SDK 로그인 API를 열지 정함. 꺼져 있으면 404 |
| `gateway.common.url` | `http://common:8000` | 로그인 때 부르는 common 주소 |
| `gateway.common.connect-timeout` | `1s` | common과 연결을 맺는 시간 |
| `gateway.common.timeout` | `5s` | common 로그인 응답을 본문까지 다 받는 시간 |

- `gateway.route.source`의 값. 두 원천을 합쳐 쓰지 않습니다.

  | 값 | 요청을 처리하는 라우트 | DB의 `tagw.apis` | 준비 상태(readiness) |
  |---|---|---|---|
  | `properties` | 설정 파일 | 읽지 않음 | 기동하면 UP |
  | `compare` | 설정 파일 | 기동한 뒤와 30초마다 읽어서 비교만 하고 결과를 로그에 남김 | 기동하면 UP |
  | `database` | `tagw.apis`의 활성 행. 설정 파일의 라우트는 쓰지 않음 | 기동한 뒤, 신호를 받을 때, 30초마다 읽음 | 첫 적재가 끝나야 UP |

- 설정 파일의 서비스 라우트는 `application-dev.properties`에만 있습니다. `test`, `prod`에는 라우트가 없고 로그인도 꺼져 있습니다.
- 서비스 하나에 4줄이고, 번호(`[0]`)는 0부터 빠짐없이 이어야 합니다.

  ```properties
  spring.cloud.gateway.server.webflux.routes[0].id=bond-order
  spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/app/bond-order/**
  spring.cloud.gateway.server.webflux.routes[0].filters[0]=StripPrefix=2
  spring.cloud.gateway.server.webflux.routes[0].uri=http://bond-order:8000
  ```

- 연결된 서비스 30개: `bond-order`, `bond-market-making-order`, `bond-execution-result-query`, `bond-algorithm`, `bond-algorithm-query`, `batch-scheduler`, `algorithm-simulator`, `common`, `common-query`, `data-management`, `data-management-query`, `market-indicator-management`, `market-indicator-management-query`, `risk-management`, `risk-management-query`, `portfolio`, `portfolio-query`, `rule`, `rule-query`, `kill-switch-order`, `kill-switch-order-query`, `krx-bond-interface`, `krx-bond-interface-query`, `fix-engine-interface`, `fix-engine-interface-query`, `legacy-interface`, `derivative-order`, `derivative-execution-result-query`, `websocket`, `krx-bond-market-data-socket`
- 서비스를 더하거나 빼면 `DevRouteConfigTest`의 목록과 이 목록도 고칩니다. DB에 라우트를 넣은 뒤에는 `tagw.apis`에도 같은 서비스를 넣습니다 ([runbook.md](runbook.md) 2-2절).
