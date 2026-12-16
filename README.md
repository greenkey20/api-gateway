# api_gateway

tradeGene 화면·외부 호출과 기존 MSA 사이에 서는 API Gateway 모듈 (Spring Cloud Gateway WebFlux판).

## 개요

- 기존 MSA 코드를 바꾸지 않고 한 입구에서 아래를 처리함
  - 인증 (JWT 검증)·신원 헤더 전파
  - API별 권한·사용량 제한
  - 장애 격리 (타임아웃·서킷 브레이커)
  - 요청 추적 (추적 ID)·접근 로그·지표
- 요청 흐름: 요청 → 추적 ID 부여 → JWT 검증 → 신원 헤더 교체 → API 권한·정책 확인 → 하위 서비스 전달 → 접근 로그 1줄

## 업무 배경

- 서비스마다 흩어진 인증·신원 처리를 한 곳에 모아 신뢰 경계를 다시 세움
- 하위 서비스 응답을 기다리는 동안 스레드를 붙잡지 않도록 WebFlux(Netty)로 만듦 → API별 장애 격리
- 기존 경로는 그대로 두고 게이트웨이 경로를 따로 둠 (기존 경로 = 되돌림 경로)

## 주요 기능

| 기능 | 상태 |
|---|---|
| 기동 골격 (Netty)·지표/헬스 경로·패키지 의존 규칙 테스트 | 구현됨 |
| JWT 검증·신원 헤더 교체 | 미구현 |
| API 목록·권한·정책 관리 API, 관리 화면 | 미구현 |
| 사용량 제한·타임아웃·서킷 브레이커 | 미구현 |
| 추적 ID·접근 로그 | 미구현 |

## 기술 스택

| 항목 | 값 |
|---|---|
| 언어·빌드 | Java 17 (Gradle toolchain), Gradle 8.14 (wrapper) |
| 프레임워크 | Spring Boot 3.5.16, Spring Cloud 2025.0.3 (`spring-cloud-starter-gateway-server-webflux`) |
| 웹 서버 | Reactor Netty (서블릿·Tomcat 없음) |
| 관측 | Spring Boot Actuator, Micrometer Prometheus |
| 테스트 | JUnit 5, Spring Boot Test, Reactor Test, ArchUnit |
| 공통 라이브러리 | `tradegene-starter` 사용 안 함 (MVC 전용) |

## 실행

```bash
cd api_gateway
./gradlew bootRun
```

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

- 산출물: `build/libs/api_gateway-1.0.0.jar`

## 테스트 실행

```bash
./gradlew test                                   # 전체
./gradlew test --tests '*ApiGatewayBootTest*'    # 하나만
```

| 테스트 | 확인 내용 |
|---|---|
| `ApiGatewayBootTest` | Netty로 기동, 서블릿·Tomcat·Spring MVC·`tradegene-starter` 클래스 없음 |
| `ActuatorEndpointTest` | readiness·liveness·Prometheus 200, 노출하지 않은 관리 엔드포인트 404 |
| `ArchitectureTest` | 패키지 의존 규칙 (domain → infrastructure 금지 등) |
| `ArchitectureRuleSelfTest` | 위반 고정 클래스로 규칙이 실제로 위반을 잡는지 확인 |

- 테스트는 외부 통신 없이 로컬에서만 돎 (임의 포트로 기동)

## 패키지 구조

```
com.tradegene.api_gateway
├── ApiGatewayApplication
└── commandservice
    ├── application/{dto, service, ports/{in, out}}
    ├── domain/{code, dto, model, service}
    └── infrastructure/{config, adapter/{web, gateway, proxy, database, messaging/{in, out}, dto}}
```

- 의존 방향: adapter(web·gateway) → ports.in → application service → domain service → ports.out ← adapter(database·proxy·messaging)
- 규칙은 `src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java`에 있고 `ArchitectureTest`가 강제함

## 문서

| 문서 | 내용 |
|---|---|
| `guide/architecture.md` | 구성·요청 흐름·기존 MSA와의 약속 (작성 예정) |
| `guide/authentication.md` | JWT 발급처·검증·신원 헤더 (작성 예정) |
| `guide/api.md` | 관리 API·오류 코드·DB 표 |
| `guide/configuration.md` | 환경 변수·설정 값 (작성 예정) |
| `guide/runbook.md` | 배포·기동·장애 대응·우회·원복 (작성 예정) |
