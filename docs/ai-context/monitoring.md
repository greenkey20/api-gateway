# 로그·모니터링

## 1. 로그 형식 (VERIFIED-SRC)

- `tradegene-starter/src/main/resources/logback-spring.xml`
  - `CONSOLE`(7~11) · `FILE` RollingFileAppender(15~18)
  - 형식 `%d{yyyy-MM-dd HH:mm:ss.SSS,Asia/Seoul}%micros [%level] [%X{traceId}] [%thread] %msg%n`
- logger별 레벨을 환경 변수로 지정
  - `SQL_LOG_LEVEL` (hibernate, 28~35)
  - `KAFKA_LOG_LEVEL` (40)
  - `IO_LOG_LEVEL` (starter AOP 5종, 43~47)
  - root = `LOG_LEVEL` (49, 기본 INFO)
- helm `tradegene-woori` 차트의 백엔드 27개 deployment는 `LOG_LEVEL=ERROR` (`web`은 화면이라 없음). 나머지 차트 5개는 확인 안 함
- WebFlux 2개 (`exture`·`algorithm_matching_engine`)
  - 자체 `logback-spring.xml`의 `FILE`만 같은 형식 (`exture/src/main/resources/logback-spring.xml` 24). `CONSOLE`은 Spring 기본 색상 형식 (같은 파일 14) → 표준 출력(Loki가 읽는 쪽)은 starter와 형식이 다름 (VERIFIED-SRC, 12/15 정정)
  - MDC를 채우는 코드 없음 (`MDC`·`contextWrite`·`Hooks.enableAutomaticContextPropagation` 검색 0건)
  - INFERRED → 로그의 `[traceId]` 자리가 빔

## 2. AOP 로그 (VERIFIED-SRC, starter)

- `tradegene-starter/src/main/java/com/tradegene/aop/RestControllerAop.java` 21~46
  - `@RestController` 전체를 감싸 시작·끝에 인자 전체(29)와 결과(40)를 INFO로 기록
  - 예외 때 인자를 ERROR로 기록(46)
  - 이 logger 레벨 = `${IO_LOG_LEVEL:-ERROR}` (logback 45) → 기본값이면 INFO 인자·결과는 안 남고 ERROR 인자는 남음. `IO_LOG_LEVEL=INFO`면 둘 다, `OFF`면 둘 다 안 남음
- `ApplicationServiceAop`·`DomainServiceAop`: 서비스 예외를 ERROR로 기록 후 다시 던짐 (루트 `CLAUDE.md` 12절)
- `tradegene-starter/src/main/java/com/tradegene/web/LogController.java`: `GET/POST /api/loggers` (35·59행) 실행 중 레벨 조회·변경

## 3. 지표·헬스 (VERIFIED-SRC)

- `bond_market_making_order/src/main/resources/application-dev.properties` 21~23
  - `management.endpoints.web.base-path=/metrics`
  - `management.endpoints.web.exposure.include=prometheus,health`
  - `management.metrics.tags.application=${spring.application.name}`
- `micrometer-registry-prometheus` `runtimeOnly` (샘플·WebFlux 모듈 공통)
- helm (`k8s/helm/tradegene/tradegene-woori/templates/exture/deployment.yaml`): 파드 어노테이션 `prometheus.io/scrape·path·port·scheme`(24~28, `prometheus.enabled`일 때), 프로브 startupProbe `/metrics/health/readiness`(122~129)·readinessProbe 같은 경로(130~137)·livenessProbe `/metrics/health/liveness`(138~144) (12/15 줄 번호 정정·startupProbe 추가). bond·risk 템플릿도 startupProbe가 readiness 경로를 씀 (`bond-market-making-order/deployment.yaml` 119~142)
- `algorithm_matching_engine/src/main/resources/application.properties` 10~14: 같은 `/metrics`·`application` 태그 + `management.endpoint.health.probes.enabled=true`(13) + `management.endpoint.restart.access=unrestricted`(10행, 재시작 엔드포인트 접근 제한 없음). 노출 목록 자체도 `prometheus,health,restart,loggers`(12)
- bond·risk는 actuator 설정을 dev·prod·test 프로필 파일에만 두고 `probes.enabled`가 없음 (INFERRED: 쿠버네티스 환경 자동 감지로 probe가 켜짐). 기본 프로필에는 actuator 설정 없음
- 게이트웨이 (P2-1): 기본 `application.properties` = VERIFIED-RUN (로컬 테스트), `application-dev`·`-prod`·`-test.properties` = VERIFIED-SRC (기본과 같은 내용 확인) + dev 프로필 = VERIFIED-RUN (12/15 `SPRING_PROFILES_ACTIVE=dev`로 `ActuatorEndpointTest` 13건·`ApiGatewayBootTest` 6건 실패 0, 로그에 dev 프로필 활성 확인). prod·test 기동은 미실행. 경로·노출·태그 + `probes.enabled=true` (12/15 yml → properties, 팀 관례). Boot 테스트는 기본으로 지표 내보내기를 꺼서 테스트에 `@AutoConfigureObservability`가 필요했음

### 3-1. 개발 서버에서 Prometheus가 쓰이는 방식 (VERIFIED-RUN 2026-12-25, Grafana 조회. 운영은 UNCONFIRMED)

- 한 줄 요약: 지표는 4월부터 계속 모으고 있으나, 자동 알림 없이 사람이 Grafana에서 찾아보는 용도 (INFERRED: 조회 기록과 알림 연결 상태로 판단)
- 시작: `observability` 네임스페이스는 2026-04-14에 생김. 직접 만든 대시보드는 2026-04-14 ~ 04-29에 만들어졌고 그 뒤 수정 기록이 없음
- 보관 기간: 10일 (`storage.tsdb.retention.time=10d`) → 그보다 오래된 수치는 따로 적어 두어야 함

| 구분 | 내용 |
|---|---|
| 수집 대상 (서비스) | `http_server_requests_*`를 내보내는 서비스 44개. HTTP 요청, JVM, DB 연결(hikaricp), Kafka 등 Spring Boot가 자동으로 만드는 지표 |
| 직접 만든 지표 | `market_indicator_management`만 (`market_indicator_management_engine_batch_latency_seconds` 등). 다른 모듈의 `src/main/java`에서는 Micrometer 사용을 찾지 못함 (VERIFIED-SRC) |
| 수집 대상 (인프라) | Kafka, PostgreSQL(CNPG), Cilium, 서버(node-exporter) |
| 대시보드 | 40개. 서비스용은 `Spring Boot 3.x Statistics`, `Spring Boot Kafka Listeners` 2개이고 나머지는 인프라용 |
| 조회 | 최근 7일 `/api/ds/query` 232건. 매일이 아니라 며칠에 몰려 있음. Grafana 계정이 1개라 누가 봤는지 구분할 수 없고, 게이트웨이 작업에서 본 것도 섞여 있을 수 있음 |
| 알림 | 규칙 149개, 서비스 지표를 쓰는 규칙 0개. 연결된 Alertmanager 0개 → 규칙이 울려도 전달되지 않음. Grafana 알림 규칙도 0개 |

- 수집 조건은 파드의 `prometheus.io/*` 어노테이션임. `tradegene-woori` 차트의 deployment 28개 중 `web`을 뺀 27개에 있음 (VERIFIED-SRC)
- 게이트웨이에 주는 의미
  - 게이트웨이의 이상을 자동으로 알려 주는 장치가 없음 → 전환할 때는 사람이 직접 지표를 봐야 함
  - 라우트별 지표를 보여 주는 대시보드는 없음 → Explore에서 `guide/runbook.md` 5-2절의 조회식을 씀

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| 로그 한 줄 형식 | REUSE | Loki 검색 방식 유지. 게이트웨이 `logback-spring.xml` = CONSOLE 1개(같은 패턴, 파일 없음), root `${LOG_LEVEL:-INFO}` (P2-2, VERIFIED-RUN `LogFormatTest` 12/16) |
| logger별 환경 변수 레벨 | REUSE | 접근 로그 전용 logger `access-log`는 환경 변수 없이 INFO로 고정 (P3-5, VERIFIED-RUN `AccessLogTest`) |
| 지표 경로·노출·태그 | REUSE | 기존 Grafana·수집 설정 그대로 |
| 직접 만드는 지표의 이름 | REUSE | 모듈 이름으로 시작함 (`market_indicator_management`의 `KrxIndicatorLiveEngineRuntime.java` 72, `application.properties` 29). 게이트웨이 = `api-gateway.requests` (P5-1, VERIFIED-RUN `RouteMetricsTest`) |
| 라우트별 하위 서비스 지표 | 선례 없음 | 라이브러리 `spring.cloud.gateway.requests`. 설정이 없어도 켜짐 (VERIFIED-RUN 개발 서버 12/24). 401과 시간 초과 504는 기록되지 않음 (VERIFIED-RUN `RouteMetricsTest`) |
| 인자·결과 전체 로그 | AVOID | 게이트웨이는 본문·토큰 기록 금지 |
| 매칭엔진의 `restart` 엔드포인트 무제한 노출 | AVOID | 게이트웨이는 `prometheus,health`만 노출 [제안] |
| WebFlux traceId 채우기 | ADAPT | 선례 없음. 게이트웨이 코드가 로그를 남기는 순간에만 `MDC.putCloseable`로 넣고 바로 뺌 (P3-5, VERIFIED-RUN `AccessLogTest`). 프레임워크 로그의 칸은 비어 있음 |
| 실행 중 레벨 변경 API | INVESTIGATE | 필요 여부 미정, 노출 시 관리 경로 보호 필요 |
