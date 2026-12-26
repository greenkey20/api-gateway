# 저장소·모듈 구조

## 1. 구조

- VERIFIED-SRC 루트 Gradle 빌드 없음 (루트에 `settings.gradle`·`build.gradle` 없음). `build.gradle`을 가진 독립 Gradle 프로젝트 45개
  - 각 `settings.gradle`은 `rootProject.name`만 가짐
  - 예외: `algorithm_simulator/settings.gradle` 6행 `bondAlgorithmDir` 정의 → 14행 `includeBuild` (합성 빌드로 `bond_algorithm` 소스 사용)
  - 45개 = 실행 모듈 44 + 라이브러리 `tradegene-starter` 1
- 그 밖의 최상위 폴더
  - `tradegene-web` (Next.js), `tradegene-desktop` (Electron)
  - `_algo_*` 9개 (알고리즘 팀 문서·DDL·엑셀), `0.etc`, `proposals`, `branches`, `woori_in_20261125` (반입 묶음)
  - `k8s/helm` (읽기 전용)

## 2. 버전 (VERIFIED-SRC, 각 `build.gradle`)

| 항목 | 값 | 예외 |
|---|---|---|
| Spring Boot | 3.5.16 (45개 모두) | — |
| Java toolchain | 17 (45개 모두) | — |
| Spring Cloud BOM | 2025.0.3 (42개) | `fix_engine_client`·`krx_bond_market_data_socket`·`krx_tcp_client`는 `springCloudVersion` 없음 |
| 웹 스택 | 실행 모듈 중 MVC `spring-boot-starter-web` 42개 (+ starter의 `compileOnly` 1) | WebFlux 2개: `algorithm_matching_engine`·`exture` (둘 다 Thymeleaf, starter 미참조) |
| JWT 라이브러리 | jjwt 0.11.5 | `common`·`auth`만 사용 |
| Spring Security | `common`·`auth`만 | — |

## 3. 중점 모듈 역할 (VERIFIED-SRC)

| 모듈 | 역할 | 근거 |
|---|---|---|
| `tradegene-starter` | 공통 jar. 자동 설정 11개. 의존은 모두 `compileOnly` → 실제 라이브러리는 쓰는 모듈이 가져옴 | `tradegene-starter/build.gradle`, `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` |
| `common` | 사용자·역할·메뉴·메뉴 권한·조직·상품·휴일 등 공통 기준 데이터 등록·수정 + 일반 로그인 JWT 발급 | `@RequestMapping` 16개, `UserController.login` 169행 |
| `common_query` | `common` 자원 조회 + `redis-monitoring`·`business-creation-log` | `@RequestMapping` 16개 |
| `auth` | SSO·별도 로그인 JWT 발급, 로그인 여부 확인 (`/api/user/is-login`) | `UserController`·`SSOController`·`WooriSSOController` |
| `bond_market_making_order` | 새 모듈 표준 샘플 (루트 `CLAUDE.md` 6절) | — |
| `algorithm_matching_engine` | WebFlux·starter 미사용, 표준 패키지 뼈대 유지 | `build.gradle` 1~3행 주석 |
| `exture` | WebFlux + Thymeleaf, 자체 패키지 구조 (`batch`·`channel`·`system`) | — |

- 그 밖의 업무 모듈 역할은 이 분석에서 확인하지 않음 (이름으로 단정하지 않음)

## 4. 의존

- VERIFIED-SRC 빌드 시점 의존
  - starter jar 파일 참조: `implementation files('../tradegene-starter/build/libs/tradegene-starter-1.0.0-plain.jar')` (예: `auth/build.gradle` 42행) — WebFlux 2개를 뺀 실행 모듈 42개 전부
  - `algorithm_simulator` → `bond_algorithm` 합성 빌드
  - 빌드 순환 없음
- VERIFIED-SRC 실행 시점 의존 = Feign HTTP (각 모듈 `application-dev.properties`의 `feign.client.*` 키)
  - 자주 호출되는 대상: `common`·`common-query`·`portfolio(-query)`·`data-management(-query)`
  - 양방향 호출: `common` ↔ `portfolio`, `bond_order` ↔ `bond_execution_result`
  - `common_query`는 `common-query` 키를 가짐 (자기 호출 여부 UNCONFIRMED)
- VERIFIED-SRC starter 변경 = starter를 쓰는 모든 모듈 재배포 (루트 `CLAUDE.md` 1절)
- INFERRED 게이트웨이는 빌드 의존 0, 실행 시점에는 `common-query`(사용자 조회)와 라우팅 대상만 호출

## 5. 실행·배포

- VERIFIED-SRC 진입점 `*Application.java` 1개씩, `@SpringBootApplication`
  - `@EnableFeignClients`: 실행 모듈 36개의 `*Application.java`에 있음. 없는 곳 = `auth`·`algorithm_matching_engine`·`exture`·`fix_engine_client`·`krx_bond_market_data_socket`·`krx_tcp_client`·`market_indicator_management`·`market_indicator_management_query`
- VERIFIED-SRC 프로필 `application.properties` + `application-{dev,prod,test}.properties`, 선택 = `SPRING_PROFILES_ACTIVE` (helm)
- VERIFIED-SRC 접속 값은 환경 변수: `DB_URL`·`DB_USER`·`DB_PASSWORD`·`KAFKA_SERVERS`·`REDIS_HOST` (`common` dev·prod 기준)
  - 일부 값은 설정 파일에 직접 있음. 관리 방식은 이 문서 범위 밖
- VERIFIED-SRC 이름 규칙 (`exture/Jenkinsfile`·`Dockerfile`)
  - 폴더 = `rootProject.name` = jar 이름 `build/libs/<폴더>-1.0.0.jar`
  - 배포 이름 = `BASE_NAME.replace('_', '-')`
  - `spring.application.name`은 kebab-case (예 `bond-market-making-order`)
- VERIFIED-SRC 빌드·배포: Jenkins `./gradlew build -x test` → `eclipse-temurin` 17 JRE 이미지 → push → `rollout restart`
  - 서버 빌드에서 테스트가 돌지 않음
- VERIFIED-SRC helm 차트 6개 (`k8s/helm/tradegene/`)

| 차트 | 모듈 수 |
|---|---|
| `tradegene-woori` | 28 |
| `tradegene-woori-algo` | 8 |
| `tradegene-woori-der` | 3 |
| `tradegene-woori-dev` | 1 |
| `tradegene-woori-fep` | 2 |
| `tradegene-woori-fix` | 3 |

  - 모두 values-dev·prod 있음
  - VERIFIED-SRC 구성 (`templates/` 폴더 이름)
    - `tradegene-woori` = 업무 MSA (`common`·`common-query`·`exture`·`web` 등)
    - `tradegene-woori-dev` = `ifinfo-dev-tools` 1개뿐
  - VERIFIED-SRC 두 차트의 dev values `gateway.name`·`gateway.namespace` (HTTPRoute parentRef)가 같음
  - VERIFIED-SRC 차트 Jenkinsfile 범위
    - lint → package → Harbor push까지
    - ArgoCD refresh 단계는 주석 처리됨
    - 차트를 어느 namespace에 설치하는지 정하는 ArgoCD 앱 설정은 저장소에 없음
- VERIFIED-SRC helm values 구조 (`tradegene-woori/values-dev.yaml`, 키 이름만 확인 — 값은 읽지 않음)
  - 최상위: `project`·`hostNetwork`·`connections`(`database.type·plain·secret`, `kafkaServers`, `redisHost`, `redisPort`)·`replicas.<모듈>`·`deployment.strategy`·`profiles`·`image`·`web`·`prometheus.path·enabled`·`imagePullSecrets`·`serviceAccount`·`podSecurityContext`·`securityContext`·`service.microservice.<모듈>`(포트)·`ingress`·`gateway`
  - 모듈별 칸 = `replicas.<camelCase 모듈>`·`service.microservice.<camelCase 모듈>`·(선택) `hostNetwork.<모듈>` → 게이트웨이 추가 시 `apiGateway` 칸이 생김 [제안]
  - DB 접속: `connections.database.type`이 `secret`이면 Secret의 `url`·`user`·`password` 키, `plain`이면 values 파일 값 (`templates/exture/deployment.yaml` 77~102). **6개 차트 dev 모두 `plain`** → dev values 파일에 접속 정보가 들어 있음. 읽거나 복사하지 않음
  - deployment env: `SPRING_PROFILES_ACTIVE`, `SQL_LOG_LEVEL`·`KAFKA_LOG_LEVEL`·`LOG_LEVEL`·`IO_LOG_LEVEL` = `ERROR` 고정, `DB_URL`·`DB_USER`·`DB_PASSWORD`, `KAFKA_SERVERS`, `REDIS_HOST`·`REDIS_PORT` (exture 66~109)
  - JWT 서명 키를 넘기는 env·Secret 칸 없음 → 게이트웨이 서명 키 전달 방식은 새로 정해야 함 (open-questions Q21)
- VERIFIED-SRC HTTPRoute (`tradegene-woori/templates/exture/httproute.yaml`)
  - `PathPrefix /app/<이름>` → `URLRewrite ReplacePrefixMatch /` + `X-Forwarded-Prefix` 추가
  - backend 포트 8000, parentRef = `.Values.gateway.name/namespace`
  - VERIFIED-SRC 모든 모듈이 이 꼴 (`/app/<서비스명>`), `web`만 `PathPrefix /` (`templates/web/httproute.yaml`)
- VERIFIED-SRC deployment (`tradegene-woori/templates/rule-query/deployment.yaml`, 2026-12-17 P2-4 확인)
  - 이미지 = `{registry}/{repository}/<폴더 이름(snake_case)>{suffix}:{version}` → Jenkins가 push하는 `${BASE_NAME}${SITE}`(`<폴더>_woori`)와 맞음
  - VERIFIED-SRC 예외: 게이트웨이 Jenkinsfile만 `SITE = ""` (인프라 r16625) → 이미지 `api_gateway`. 기존 차트 밖 별도 배포·전용 주소(NodePort)로 보임 (INFERRED, 인프라 의도 미확인)
  - `podAntiAffinity` `requiredDuringScheduling…` (`topologyKey: kubernetes.io/hostname`) → 같은 앱 파드는 노드마다 1개, 복제 수 > 노드 수면 `Pending`
  - 검사: startup·readiness = `/metrics/health/readiness`, liveness = `/metrics/health/liveness` (startup 20초 대기·10초 주기·10회, readiness 5초·5초·10회, liveness 30초·15초·3회)
  - 로그 볼륨 `/logs` = `emptyDir` (115, 145행). 파드가 없어지면 파일 로그도 없어짐
  - Prometheus 어노테이션 포트 = `service.microservice.<모듈>`, 경로 = values `prometheus.path`
  - VERIFIED-SRC dev values `replicas` 28개 모듈 모두 `1`
- UNCONFIRMED 개발 서버가 쓰는 차트 (`tradegene-woori` vs `tradegene-woori-dev`)
  - 저장소만으로는 알 수 없음 (ArgoCD 앱 설정 없음)
  - 차트 선택은 인프라에 위임 (open-questions Q10 해결). 배포를 부탁할 때 기존 MSA와 같은 namespace를 요청함 → `http://<서비스명>:8000` 호출 전제
