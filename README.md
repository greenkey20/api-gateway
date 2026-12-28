# api_gateway

tradeGene 화면·외부 호출과 기존 MSA 사이에 서는 API Gateway 모듈 (Spring Cloud Gateway Server WebFlux).

## 개요

- 기존 MSA 코드를 바꾸지 않고 한 입구에서 아래를 처리함
  - 인증 (JWT 검증)·신원 헤더 전파
  - API별 권한·사용량 제한
  - 장애 격리 (타임아웃·서킷 브레이커)
  - 요청 추적 (`trace_id`)·접근 로그·지표
- 요청 흐름: 요청 → `trace_id` 부여 → JWT 검증 → 신원 헤더 교체 → API 권한·정책 확인 → 하위 서비스 전달 → 접근 로그 1줄

## 업무 배경

- 서비스마다 흩어진 인증·신원 처리를 한 곳에 모아 신뢰 경계를 다시 세움
- 하위 서비스 응답을 기다리는 동안 스레드를 붙잡지 않도록 WebFlux(Netty)로 만듦 → API별 장애 격리
- 기존 경로는 그대로 두고 게이트웨이 경로를 따로 둠 (기존 경로 = 되돌림 경로). 운영에서는 전환을 마친 뒤 기존 경로를 닫고, 되돌릴 때 다시 엶 (`guide/runbook.md` 4절)

## 주요 기능

| 기능 | 상태 |
|---|---|
| 기동 골격 (Netty)·지표/헬스 경로·패키지 의존 규칙 테스트 | 구현됨 |
| 예약 경로 전달 차단, 테스트 기반(목 서버·BlockHound·외부 연결 차단기) | 구현됨 |
| 공통 약속: 공통 응답 형식(`ApiResponse`)·오류 코드·로그 한 줄 형식·CORS | 구현됨 |
| JWT 검증(common, auth, 게이트웨이 토큰), 신원 헤더 교체 | 구현됨 (auth 토큰은 로그인 아이디 조회가 없어 아직 거절) |
| SDK 로그인과 게이트웨이 토큰, 서비스 라우트 | 구현됨 (개발 서버 설정에서만 켬). 개발 서버에서 로그인과 서비스 연결을 확인함 (확인한 범위 = `guide/runbook.md` 3절) |
| 하위 요청 전체 시간 제한 130초, 연결 실패와 시간 초과 구분 | 구현됨 |
| 화면의 웹 세션 쿠키 확인, 허용한 화면 주소만 받기, 웹소켓 | 구현됨 (화면은 아직 연결 전) |
| DB의 API 목록(`tagw.apis`)으로 라우트 만들기 | 구현됨 (기본은 꺼짐, 켜는 순서 = `guide/runbook.md` 2-2절) |
| 라우트 변경을 모든 게이트웨이에 반영 (Redis 신호, 30초 주기) | 구현됨 (라우트를 DB에서 가져올 때만, ADR-040) |
| API 목록 관리 API (등록, 수정, 취소, 목록 조회) | 구현됨 (기본은 꺼짐, 규격 = `guide/api.md`) |
| 권한·정책 관리 API, 관리 화면 | 미구현 |
| 사용량 제한·API별 타임아웃·서킷 브레이커 | 미구현 |
| `trace_id`·접근 로그 | 구현됨 |

## 기술 스택

| 항목 | 값 |
|---|---|
| 언어·빌드 | Java 17 (Gradle toolchain), Gradle 8.14 (wrapper) |
| 프레임워크 | Spring Boot 3.5.16, Spring Cloud 2025.0.3 (`spring-cloud-starter-gateway-server-webflux`) |
| 웹 서버 | Reactor Netty (서블릿·Tomcat 없음) |
| DB 접근 | Spring Data R2DBC, `r2dbc-postgresql` (JPA·JDBC 드라이버 없음, ADR-002) |
| Redis | Spring Data Redis Reactive (Lettuce). 라우트가 바뀌었다는 신호에만 씀 (ADR-040) |
| 관측 | Spring Boot Actuator, Micrometer Prometheus |
| 코드 생성 | Lombok (기존 MSA와 같게 `compileOnly`·`annotationProcessor`, 버전은 Spring Boot 관리) |
| 테스트 | JUnit 5, Spring Boot Test, Reactor Test, ArchUnit, BlockHound, Testcontainers (PostgreSQL, Redis) |
| 공통 라이브러리 | `tradegene-starter` 사용 안 함 (MVC 전용) |

## 실행

```bash
cd api_gateway
./gradlew bootRun --args='--spring.profiles.active=local'
```

- JWT 서명 키가 없으면 기동하지 않음 → 먼저 `application-local.properties`를 만듦 (`guide/configuration.md` 2-3절)
- 환경 변수 `DB_URL`, `DB_USER`, `DB_PASSWORD`가 없어도 기동하지 않음 (`guide/configuration.md` 2-1절). 그 주소의 DB가 떠 있을 필요는 없음

- 포트: 8000 (`src/main/resources/application.properties`)
- 지표·헬스 경로 (Actuator 기준 경로 = `/metrics`)

| 경로 | 내용 |
|---|---|
| `/metrics/health/readiness` | 준비 상태 (`{"status":"UP"}`) |
| `/metrics/health/liveness` | 생존 상태 |
| `/metrics/prometheus` | Prometheus 지표 (태그 `application="api-gateway"`) |

- 위 경로 밖의 관리 엔드포인트(`env`·`beans`·`loggers`·`gateway` 등)는 노출하지 않음 (404)

## 빌드

```bash
./gradlew build            # 테스트 포함
./gradlew build -x test    # 테스트 제외
```

- 산출물: `build/libs/api_gateway-1.0.0.jar` (`Dockerfile`이 이 이름으로 복사함 → 이름·버전을 바꾸면 `Dockerfile`도 고침)
- 서버 빌드·배포는 Jenkins가 모듈 폴더의 `Jenkinsfile`로 함 → [guide/runbook.md](guide/runbook.md)

## 테스트 실행

```bash
./gradlew test                                   # 전체
./gradlew test --tests '*ApiGatewayBootTest*'    # 하나만
```

- 커밋 전 전체 테스트는 WSL(리눅스)에서 JDK 17로 돌림. DB 테스트(`ApiStoreTest`, `ApiControllerTest`, `RouteFromDatabaseTest` 등)가 Docker로 PostgreSQL을 띄우는데, 업무 PC의 Docker는 WSL에만 있음. 서버도 리눅스임

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
./gradlew --offline test    # 라이브러리를 새로 받아야 하는 첫 1회만 --offline을 뺌
```

- Windows Gradle로도 돌릴 수 있지만 Docker가 없으면 DB 테스트를 건너뜀 → 건너뛴 것은 통과로 세지 않음

```bash
cmd.exe /c "gradlew.bat --offline test"
cmd.exe /c "gradlew.bat --offline test --tests *CorsTest*"
```

- 같은 폴더에서 WSL과 Windows Gradle을 동시에 돌리지 않음 (`build/`를 함께 씀)

- 테스트 JVM 시간대는 컨테이너와 같은 UTC로 고정함 (`build.gradle`) → 로그가 한국 시각으로 찍히는지 UTC에서 확인

| 테스트 | 확인 내용 |
|---|---|
| `ApiGatewayBootTest` | Netty로 기동, 서블릿·Tomcat·Spring MVC·`tradegene-starter`·JDBC 드라이버 클래스 없음, `DataSource` 빈 없음, 전역 필터 순서 |
| `DatabaseConfigTest` | DB 접속 설정 확인: 값이 없거나 `DB_URL` 모양이 틀리면 기동 실패, 오류 문구에 비밀번호 없음 |
| `ApiStoreTest` | API 목록 저장소를 실제 PostgreSQL로 확인: 등록, 수정, 취소, 등록/수정 기록 칸, 중복 거절, 제한 시간 (Docker가 없으면 건너뜀) |
| `ApiStoreConcurrencyTest` | 서로 다른 사용자의 저장이 겹쳐도 등록자와 수정자가 섞이지 않음, 첫 저장에 블로킹 없음 (Docker가 없으면 건너뜀) |
| `ApiTransactionTest` | `@Transactional`이 붙은 `Mono` 메서드: 오류면 저장이 되돌려지고, 결과를 받았을 때는 이미 커밋돼 있음. 앱 계정의 권한만으로 표를 잠글 수 있고 잠긴 동안에도 조회가 됨 (Docker가 없으면 건너뜀) |
| `ApiDomainServiceTest`, `ApiManagementTest` | API 목록의 등록, 수정, 취소: 거절 규칙과 코드, 저장 값과 등록/수정 기록 칸, 겹쳐 온 요청은 하나만 저장됨 (뒤의 것은 Docker가 없으면 건너뜀) |
| `ApiControllerTest`, `ApiControllerTimeoutTest`, `ApiControllerLockTimeoutTest` | 관리 API를 HTTP로 불러 확인: 저장하면 재시작 없이 라우트에 반영, 입력 오류와 코드, 반영 실패 `1008`, DB가 멎거나 잠금을 기다리다 제한 시간을 넘기면 `9999`이고 연결이 새지 않음 (Docker가 없으면 건너뜀) |
| `AdminAuthenticationTest` | 관리 API 인증: common Bearer 토큰만 통과, 그 밖의 토큰과 쿠키는 거절, 다르게 적은 경로도 막음 |
| `CommonUtilTest` | 빈 값 검사 `isNullOrBlank`, `isNullOrZero` |
| `DatabaseUnavailableTest` | DB가 없어도 기동, 헬스, 로그인, 라우트 전달이 됨 |
| `RouteDomainServiceTest`, `RouteConfigTest`, `RouteCacheStoreImplTest` | API 목록의 검증 규칙과 라우트 순서, 조회 제한 시간과 목록에 반영하는 방법, 라우트 원천 설정 값, 설정 파일과 비교하는 기준, 갱신 실패 때의 복구 |
| `DatabaseRouteTest`, `RouteFirstLoadTest`, `RouteCompareTest` | DB 목록으로 만든 라우트의 전달과 404, 재시작 없는 반영, 적재 실패와 동시 적재, 첫 적재 전의 503과 readiness, 설정 파일과의 비교 (DB 조회는 가짜) |
| `RouteFromDatabaseTest` | 실제 PostgreSQL의 행을 저장, 취소하고 다시 적재하면 반영됨 (Docker가 없으면 건너뜀) |
| `DatabaseStallTest` | 응답 없는 DB에 재적재를 되풀이해도 연결이 5개를 넘지 않음 (Docker가 없으면 건너뜀) |
| `RouteSyncTest`, `RouteSignalTest`, `RouteConsumerTest`, `RouteProducerImplTest`, `RouteServiceTest` | 게이트웨이 여러 대에 라우트 변경이 신호와 주기로 반영됨, Redis나 DB 장애 중의 동작, 신호를 보내는 조건, 적재 합치기 (Docker가 없으면 일부를 건너뜀) |
| `RedisConnectionTest`, `RedisUnavailableTest`, `RedisGuardTest` | Redis가 끊기고 다시 이어질 때의 동작, Redis가 없어도 기동, 외부 Redis 주소 차단 (Docker가 없으면 일부를 건너뜀) |
| `RedisFailureAnalyzerTest` | Redis 설정 값이 틀려 기동에 실패할 때 안내에 값이 나오지 않음, 다른 설정의 안내는 그대로임 |
| `ActuatorEndpointTest` | readiness·liveness·Prometheus 200, 노출하지 않은 관리 엔드포인트 404 |
| `ArchitectureTest` | 패키지 의존 규칙 (domain → infrastructure 금지 등), 작성 관례 규칙 (record 금지, 설정 값은 `@Value` 필드, 서비스·어댑터의 그 밖의 필드는 final, private 메서드는 `_`로 시작, 이름 접미사, 포트 = 인터페이스, `ErrorInfo`·`DomainException` 모양, 요청·응답 DTO snake_case, 표준 출력 금지), 공통 클래스 위치 (예외는 `exception`에만, `exception`, `web`, `base`, `utils` → `commandservice` 금지), 기존 서비스와 같은 모양 (엔티티는 `BaseEntity` 상속, `save(entity)`, `StoreImpl`은 저장만, `Code`는 상수만, 트랜잭션은 application service에만 등) |
| `ArchitectureRuleSelfTest` | 위반 고정 클래스로 규칙이 실제로 위반을 잡는지 확인 |
| `SourceRuleTest` | 컴파일하면 남지 않는 작성 모양을 소스에서 확인 (직접 쓴 생성자, 메서드 설명은 Javadoc이고 필드 설명은 `//`인지, `instanceof` 변수 선언, 화살표 `switch`, 와일드카드 import, 구역 주석, DTO 복사, 쓰지 않는 말). 쓰지 않는 말의 목록은 `.claude/hooks/blocked-terms.json`에서 읽음 |
| `MapperUtilTest`, `DtoCopyTest` | DTO 복사의 동작, 복사하는 곳마다 모든 칸이 채워지는지 |
| `JwtAuthenticationFilterTest` | 신원에 사용자 ID나 로그인 아이디가 없으면 `1001`로 거절하고 넘기지 않음 |
| `RouteReaderImplTest`, `RouteLoadRunnerTest` | 설정 파일의 라우트 읽기, 기동한 뒤 첫 적재를 한 번만 시작하고 실패하면 다시 함 |
| `GatewayErrorResponseTest` | 공통 응답 형식(`ApiResponse`)·칸 이름, 경로 없음 `1003`, 거절 `1002`, `extraMessage` = 오류 문구·`문구 - 추가`(`0001`), 프레임워크 4xx `1009`(원래 상태), 본문과 질의 파라미터 오류 `0001`·`0003`, 내부 오류 `9999`(`extraMessage` = 예외 원문, starter와 같음), `DomainException` 생성자 4개, 코드로 찾기(`valueOfCode`) |
| `GatewayErrorLogTest` | 오류 로그 레벨: 4xx 거절·프레임워크 4xx = WARN 한 줄(스택 없음), 5xx = ERROR + 스택, 경로 없음 = 처리기 로그 없음, 토큰·쿠키 값 미기록 |
| `TraceIdTest` | `trace_id` 덮어쓰기, 하위 요청과 응답 헤더가 같은 값, 오류 응답과 common 로그인 호출에도 있음 |
| `AccessLogTest` | 요청 1건 = 1줄 (정상, 거절, 시간 초과, 클라이언트 끊김), 인증 실패 사유, 비밀번호와 토큰 미기록, `LOG_LEVEL=ERROR`에서도 출력 |
| `RouteMetricsTest` | 라우트별 요청 수와 오류 수, 요청 전체 시간과 하위 서비스 시간의 구분, 지연 구간, 지표에 경로와 토큰 없음 |
| `LogFormatTest` | 로그 한 줄 = `시각(KST, 마이크로초) [레벨] [traceId] [스레드] 메시지`. `LOG_LEVEL`이 DEBUG여도 Redis 주소가 나오는 라이브러리 로그는 찍히지 않음 |
| `CorsTest`, `CorsConfigTest` | 허용한 화면 주소만 통과, 틀린 설정이면 기동 실패, 사전 요청 허용·거절, 하위 CORS 헤더 중복 없음, 게이트웨이 오류 응답에도 CORS 헤더 (목 하위 서버 사용) |
| `StaticRouteForwardingTest` | 정적 라우트 → 목 서버: 본문·상태·업무 헤더 그대로, 하위 404·500 그대로, 하위 중지·응답 시간 초과 = 5xx 공통 오류 형식 |
| `ReservedPathFilterTest` | 예약 경로(`/admin`·`/api`·`/metrics`)와 우회 형태(`;`·점 조각·`%2F`·`%5C`·대소문자·인코딩) 404 `1003`·하위 0건, `/apix`·actuator 정상 |
| `BlockHoundDetectionTest` | BlockHound 동작 확인: 논블로킹 스레드·서버 이벤트 루프의 블로킹 검출, `boundedElastic()` 격리는 허용 |
| `ExternalCallGuardTest` | 외부 연결 차단기 자기 검증: loopback 밖 대상 거절, 실제 채널 0 |
| `MainConfigRouteTest` | 프로필 없는 기본 설정에는 라우트 0개 |
| `CommonJwtAuthenticationTest`, `AuthJwtAuthenticationTest`, `GatewayJwtAuthenticationTest` | 발급처별 토큰의 통과와 거절 (만료, 변조, 다른 키, 교차), 신원 헤더 교체 |
| `SessionCookieAuthenticationTest` | 웹 세션 쿠키의 통과와 거절, 조각 잇기, 인증 순서, `Origin` 없는 요청 거절, 하위로 쿠키를 보내지 않음 |
| `WebSocketRouteTest` | 웹소켓 연결의 인증과 화면 주소 확인, 메시지 전달과 크기, 시간 제한 뒤 유지 |
| `UserLoginTest`, `UserLoginConnectFailureTest`, `UserLoginDisabledTest` | SDK 로그인의 성공 응답, 실패 상황별 상태와 코드, common 호출 건수, 로그에 비밀번호와 토큰 없음, 끄면 404 (관리 API도 같음) |
| `ServiceRouteTest`, `DevRouteConfigTest` | `/app/<서비스>/**` 전달, 토큰 없음 401, 없는 서비스 404, dev 설정의 라우트 목록, DB 30행으로 만든 라우트와 같은지, 관리 API가 꺼져 있는지 (dev 설정 파일이 없으면 건너뜀) |
| `ForwardedHeaderTest` | 외부에서 꾸민 `X-Forwarded-*`가 접속 IP와 경로 판정을 바꾸지 않음 |
| `RouteDeadlineTest`, `RouteDeadlineRealTimeTest` | 전체 시간 제한과 하위 연결 정리. 뒤의 것은 실제 130초를 재며 평소에는 건너뜀 |
| `HttpClientRetryTest` | 연결이 끊겨도 게이트웨이가 요청을 다시 보내지 않음 |

- 실제 130초 테스트 (약 2분 40초)

  ```bash
  cmd.exe /c "set GATEWAY_REALTIME_TEST=true&& gradlew.bat --offline test --tests *RouteDeadlineRealTimeTest"
  ```

- 테스트는 외부 통신 없이 로컬에서만 돎 (임의 포트로 기동, 하위 서비스는 테스트 안에서 띄운 목 서버 `support/MockDownstreamServer`)
  - 테스트 전용 외부 연결 차단기(`support/LoopbackOnlyHttpClientConfiguration`, 테스트 자동 설정)가 게이트웨이의 라우트와 common 호출 연결 중 loopback 밖 대상을 막음 → 그런 테스트는 실패함 (ADR-025). DB 접속 주소가 `127.0.0.1`이 아니면 테스트가 뜨지 않음 (`support/LoopbackOnlyConnectionFactoryConfiguration`). Redis 접속 주소도 `127.0.0.1`이 아니면 테스트가 뜨지 않음 (`support/LoopbackOnlyRedisConfiguration`)
- BlockHound가 모든 테스트에서 자동으로 켜짐 (`blockhound-junit-platform`, 테스트 JVM 옵션 `-XX:+AllowRedefinitionToAddDeleteMethods`) → 이벤트 루프에서 블로킹 호출이 있으면 테스트가 실패함. 예외는 리눅스의 난수 읽기 메서드 1개 (`support/SecureRandomBlockHoundIntegration`, ADR-002)

## 패키지 구조

```
com.tradegene.api_gateway
├── ApiGatewayApplication
├── exception, web, base, utils    (tradegene-starter의 같은 이름 패키지에 해당)
└── commandservice
    ├── application/{dto, service, ports/{in, out}}
    ├── domain/{code, dto, model, service}
    └── infrastructure/{config, adapter/{web, gateway, proxy, database, messaging/{in, out}, dto}}
```

- 의존 방향: adapter(web·gateway) → ports.in → application service → domain service → ports.out ← adapter(database·proxy·messaging)
- 규칙은 `src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java`에 있고 `ArchitectureTest`가 강제함
- 계층별 클래스 모양(lombok 조합·DTO·오류 enum·logger)은 기존 MSA(`bond_market_making_order`·`risk_management`)와 같게 씀

## 문서

| 문서 | 내용 |
|---|---|
| `guide/architecture.md` | 구성·요청 흐름·기존 MSA와의 약속 |
| `guide/authentication.md` | JWT 발급처·검증·신원 헤더, SDK 로그인, 관리 API 인증 |
| `guide/api.md` | SDK 로그인·하위 서비스 호출·관리 API·오류 코드·DB 표 |
| `guide/configuration.md` | 설정 파일·환경 변수·고정 값 |
| `guide/runbook.md` | 배포, 새 서비스 연결, 기동 확인, 관리 API로 라우트 바꾸기, 전환과 되돌리기, 자주 나는 문제, 장애 대응 (초안) |
