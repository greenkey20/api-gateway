# API Gateway — 기존 시스템과의 약속 (패턴 분석)

> **대체됨 (2026-12-11)**: 기준 문서는 `api_gateway/docs/ai-context/` (`patterns.md`의 `PAT-###` 카드). 이 문서는 첫 분석 기록으로만 남기고 갱신하지 않음. 검증에서 틀린 내용이 일부 발견됨

- 작성: 2026-12-11
- 대상: `tradegene_woori` (읽기만 함, 저장소 파일 수정 없음)
- 목적: 게이트웨이가 starter(공통 라이브러리)를 쓰지 않고도 기존 서비스·화면·인프라와 맞물리도록, 지켜야 할 약속을 코드 근거와 함께 정리
- 쓰임: 모듈 `CLAUDE.md` 초안, "표준과 다른 점" 보고 문안, GitHub 이슈 작성의 근거
- 서버 주소·비밀 값은 적지 않음

---

## 0. 요약 — 게이트웨이가 지킬 약속

| # | 약속 | 기존 동작 | 게이트웨이가 할 일 | 근거 |
|---|---|---|---|---|
| 1 | 신원·추적 헤더 이름 | `trace_id`·`user_id`·`entity_id`·`portfolio_id`·`employee_number` (snake_case) | 같은 이름으로 전달 | starter `WebInterceptor` |
| 2 | 숫자 헤더 형식 | `user_id`·`entity_id`·`portfolio_id`는 `NumberUtils.toLong` → 숫자가 아니면 0 | 숫자 문자열로 채움 | `WebInterceptor` |
| 3 | 추적 ID 이어받기 | `trace_id`가 있으면 그대로, 없으면 새 UUID | UUID 1개를 넣으면 하위 서비스가 그대로 씀 | `WebInterceptor` |
| 4 | 사번 값의 출처 | 화면이 `employee_number` = 세션 `username` = `user_defined_field`(사번) | common `sub`(사번) / auth는 조회한 `user_defined_field` | `use-api-headers.ts`, `[...nextauth].page.ts` |
| 5 | 응답 봉투 | `{status: "success"\|"error", content}` | 게이트웨이 자체 오류도 같은 봉투 | starter `ApiResponse` |
| 6 | 오류 내용 칸 | `content = {errorCode, errorMessage, extraMessage}` (camelCase) | 같은 칸 이름(camelCase) | `ErrorDto`, 화면 `api/common/handler.ts` |
| 7 | 성공 본문 칸 | snake_case (`@JsonNaming` DTO마다) | 관리 API DTO도 snake_case | `MenuScrollResponse` 등 |
| 8 | CORS | 모든 origin 패턴, GET·POST, 모든 헤더, credentials 허용 | 같은 정책 | starter `WebMvcAutoConfiguration` |
| 9 | 로그 한 줄 형식 | `시각(KST, 마이크로초) [레벨] [traceId] [스레드] 메시지` | 같은 형식 → Loki 검색 방식 그대로 | starter `logback-spring.xml` |
| 10 | 지표·헬스 경로 | `/metrics/prometheus`, `/metrics/health/readiness`·`liveness`, 태그 `application` | 같은 경로·태그 | 샘플 `application-dev.properties`, helm deployment |
| 11 | 포트·서비스 주소 | dev 포트 8000, 서비스끼리 `http://<서비스명>:8000` | 같음 (라우팅 대상도 이 형식) | 샘플 `application-dev.properties` |
| 12 | 배포 환경 변수 | `SPRING_PROFILES_ACTIVE`, `DB_URL`·`DB_USER`(+Secret), `KAFKA_SERVERS`, `REDIS_HOST`·`REDIS_PORT`, `*_LOG_LEVEL` | 같은 이름으로 읽음 | helm `templates/exture/deployment.yaml` |
| 13 | 관리 API 형식 | `POST /api/<자원>/register·modify·cancel`, `GET /api/<자원>/scroll`(keyset) | 같은 형식 | common `MenuController`, common-query `MenuController` |
| 14 | 사용자 조회 | `GET <common-query>/api/user/detail-all?user_id=` | auth 토큰의 사번·역할 조회 | common-query `UserController` |
| 15 | 감사 칸 | `created_by`·`created_at`·`last_modified_by`·`last_modified_at` | 게이트웨이 표도 같은 칸 | starter `BaseEntity` |

---

## 1. 요청 헤더 (신원·추적)

- 하위 서비스가 읽는 헤더: `WebInterceptor.preHandle`
  - `trace_id`, `user_id`, `entity_id`, `portfolio_id`, `employee_number` 5개
  - `user_id`·`entity_id`·`portfolio_id`는 `NumberUtils.toLong`으로 바꿈 → 빈칸·문자면 0
  - `employee_number`는 문자열 그대로
  - `trace_id`가 비면 새 UUID, 있으면 그대로 사용 → MDC 키 `traceId`에 넣음
- 서비스끼리 전달: `FeignInterceptor`
  - 위 5개 + `saga_name` (받는 쪽 `WebInterceptor`는 `saga_name`을 읽지 않음 → 게이트웨이 관여 없음)
- Kafka 전달: `KafkaProducerInterceptor`
  - 헤더 이름은 camelCase(`traceId`·`userId`·`entityId`·`portfolioId`·`employeeNumber`·`sagaName`) — HTTP 헤더와 이름이 다름
  - 게이트웨이와는 무관. 추적 ID 연결 검증 때 Kafka 이후 구간은 이 이름으로 봄
- 화면이 보내는 값: `hooks/use-api-headers.ts`
  - `user_id` = 세션 `user_id` (users id)
  - `employee_number` = 세션 `username` = `user_defined_field`(사번) — 일반 로그인·SSO 모두 (`[...nextauth].page.ts`)
  - `entity_id` = 세션 `organization_id` (로그인 때 detail-all의 `entity_id`, 화면에서 바뀜)
  - `portfolio_id` = 세션 `portfolio_id` (화면에서 바뀜)
- → 설계의 Sanitize 매핑(`user_id` ← `userId`/auth `sub`, `employee_number` ← common `sub`/auth 조회 결과)과 기존 화면 값이 일치함

## 2. 응답·오류 형식

- 성공: `ApiResponse.success(content)` → `{"status":"success","content":{...}}`, HTTP 200
- 실패: `RestErrorHandler` → `{"status":"error","content":{"errorCode","errorMessage","extraMessage"}}`
  - `ErrorDto`에는 `@JsonNaming`이 없음 → 오류 칸만 camelCase. 화면 `api/common/handler.ts`도 camelCase로 읽음
  - 성공 본문 DTO는 클래스마다 `@JsonNaming(SnakeCase)` → snake_case
- 오류 코드: starter `ErrorInfo` = `0001`(필수 누락·400), `0002`(유효하지 않은 거래·400), `0003`(입력값·400), `0004`(이미 처리·400), `9999`(시스템·500)
  - 401·403·404·429·503·504에 해당하는 코드 없음
- 게이트웨이 적용
  - 게이트웨이가 직접 만드는 오류(토큰 없음·만료, 권한 없음, 미등록 API, 한도 초과, 하위 서비스 장애·타임아웃)는 같은 봉투 + camelCase 칸으로 응답
  - 코드는 게이트웨이 전용 값으로 정함(예: `GW01`…). starter `ErrorInfo`에 추가하지 않음(starter 수정 = 전체 재배포)
  - 하위 서비스 응답 본문은 바꾸지 않고 그대로 전달

## 3. CORS·쿠키

- 기존 서비스 CORS: `/**`, `allowedOriginPatterns("*")`, `GET`·`POST`, 모든 헤더, `allowCredentials(true)`
- 화면 axios: `withCredentials = true` → 브라우저가 쿠키를 함께 보냄
- 게이트웨이 적용
  - CORS 정책을 같게 둠 (GET·POST만)
  - 하위 서비스도 CORS 헤더를 붙이므로 응답 헤더 중복 제거 필요(Spring Cloud Gateway `DedupeResponseHeader` 등)
- 확인 필요 (아래 9절)
  - common 쿠키 `test_token`은 `Secure`(HTTPS 전용) → http인 개발 서버 주소에서는 브라우저가 저장·전송하지 않을 수 있음
  - 화면 로그인은 NextAuth 서버 쪽에서 토큰을 받으므로 지금까지 문제가 드러나지 않았을 가능성
  - 브라우저에서 게이트웨이를 부를 때 common 토큰이 실제로 실려 오는지 DevTools(Application → Cookies)로 확인 필요

## 4. 로그

- starter 로그 형식 (`logback-spring.xml`)
  - `%d{yyyy-MM-dd HH:mm:ss.SSS,Asia/Seoul}%micros [%level] [%X{traceId}] [%thread] %msg%n`
  - 콘솔 + 파일(`logs/${APP_NAME}.%d-%i.log`, 30일, 100MB)
  - 레벨은 환경 변수: `LOG_LEVEL`(root), `SQL_LOG_LEVEL`, `KAFKA_LOG_LEVEL`, `IO_LOG_LEVEL`
- helm deployment: 모든 모듈이 `LOG_LEVEL=ERROR` (web 제외)
  - → 게이트웨이 접근 로그를 INFO로 찍으면 개발 서버에서 나오지 않음
  - → 접근 로그 전용 logger 이름을 두고 그 logger만 INFO로 지정(logback 설정 또는 별도 환경 변수)
- WebFlux일 때
  - MDC는 스레드 기준이라 이벤트 루프에서 그대로 쓸 수 없음
  - 접근 로그는 메시지 안에 `trace_id`를 직접 넣거나, Reactor context-propagation으로 MDC 채움
  - 어느 쪽이든 한 줄 형식은 위와 같게 맞춤 → Loki에서 `|= "<UUID>"` 검색이 그대로 통함
- 기록하지 않음: 요청 본문, 토큰 값 (설계 문서와 같음)

## 5. 지표·헬스

- 샘플 모듈 `application-dev.properties`
  - `management.endpoints.web.base-path=/metrics`
  - `management.endpoints.web.exposure.include=prometheus,health`
  - `management.metrics.tags.application=${spring.application.name}`
- helm
  - 파드 어노테이션: `prometheus.io/scrape·path·port·scheme`, path = `/metrics/prometheus` (`values-dev.yaml`)
  - 프로브: startup·readiness = `/metrics/health/readiness`, liveness = `/metrics/health/liveness`
- 게이트웨이 적용
  - 같은 base-path·노출·태그 → 기존 Grafana 쿼리 형식 그대로 사용
  - 게이트웨이 자체 경로(`/metrics/**`, 관리 화면, 관리 API)는 라우팅 대상에서 빼고 먼저 처리

## 6. 배포 설정

- 포트: 로컬 `application.properties`는 모듈마다 다름(예: 9003), dev 프로필은 8000
- 서비스 주소: dev 프로필에서 `http://<서비스명>:8000` (예: `common-query`) → 게이트웨이 라우팅 대상도 이 형식
- 환경 변수 (helm `templates/<모듈>/deployment.yaml`)
  - `SPRING_PROFILES_ACTIVE`(= `values.profiles`, dev), `DB_URL`·`DB_USER`(Secret 또는 plain), `KAFKA_SERVERS`, `REDIS_HOST`·`REDIS_PORT`, 로그 레벨 4종
- values 키 (`values-dev.yaml`): `replicas.<모듈>`, `service.microservice.<모듈>: "8000"`, `hostNetwork.<모듈>`, `prometheus.enabled·path`, `gateway.enabled`·`ingress.enabled`
- deployment 공통
  - `podAntiAffinity` required (호스트당 1개) → 2대 운영 시 노드 2개 필요
  - 로그 볼륨 `/logs`(emptyDir)
- Dockerfile: `eclipse-temurin` JRE, `build/libs/<모듈>-1.0.0.jar` 복사 후 `java -jar`
- Jenkinsfile: gradle build → 이미지 빌드·push → rollout restart
- helm 템플릿 작성·첫 설치: 인프라 (12/11 확인)
- 설정 파일 형식: 대부분 `.properties`, exture는 `.yml` → 게이트웨이는 라우트 설정이 길어 `.yml` 권장 (exture 선례)

## 7. 관리 API 형식 (common 기준)

- command 모듈 (common)
  - `@RequestMapping("/api/<자원>")`, `POST /register`·`/modify`·`/cancel`, `@RequestBody`
  - 응답 `ResponseEntity<ApiResponse<<자원>RegisterResponse>>`, HTTP 200
  - 흐름: controller → `<자원>UseCase` → `…UseCaseInput/Output`
- query 모듈 (common-query, 모듈 분리)
  - `GET /api/<자원>/scroll`, `@QueryString`(질의 문자열 → snake_case DTO, starter `QueryStringArgumentResolver`)
  - 요청: `ScrollRequestDto.page_size` + 검색 조건 + keyset(`last_<키>`)
  - 응답: `ScrollPagingResponseDto`(`total_elements`, `has_next`) + `grid` 행 목록
  - 화면 타입 `KeysetInfo`(`total_elements`, `has_next`, `total_count?`, `next_key?`)
- 게이트웨이 적용
  - 같은 경로 형식·요청·응답 형식 → 이후 tradegene-web 편입 때 화면 코드 패턴 그대로 사용
  - command/query 모듈 분리는 하지 않음(한 모듈) → "표준과 다른 점"에 포함

## 8. 사용자 조회 (auth 토큰용)

- `GET <common-query>/api/user/detail-all?user_id=<id>` → `ApiResponse<UserDetailAllResponse>`
- 쓸 칸 (snake_case)
  - `user_defined_field` → `employee_number`
  - `role_id`·`role_type_code`·`role_identification` → API 권한 판정
  - `cancel_yn`·`valid_yn` → 취소·무효 사용자 처리 (common 로그인의 판정 기준과 맞출 것, 9절)
- 호출할 때 게이트웨이가 만든 `trace_id`를 헤더에 붙임 → 조회 로그도 같은 추적 ID
- dev 주소: `http://common-query:8000`

## 9. 확인 필요 (다음 단계)

| # | 항목 | 왜 | 방법 |
|---|---|---|---|
| 1 | `test_token`(Secure) 쿠키가 http 개발 서버에서 브라우저에 실리는지 | 안 실리면 브라우저 → 게이트웨이 호출에서 common 토큰을 못 받음 | 업무 PC 브라우저 DevTools → Application → Cookies |
| 2 | 개발 서버가 쓰는 차트 | `tradegene-woori`와 `tradegene-woori-dev`(템플릿 거의 없음) 둘 다 있음 | 인프라에 MSA명 전달할 때 함께 확인 |
| 3 | 접근 로그 레벨 지정 방법 | 모든 모듈 `LOG_LEVEL=ERROR` | logback logger 개별 지정으로 해결 가능한지 로컬 확인 |
| 4 | 게이트웨이 표 스키마 이름 | 기존 `trg`·`tmim` 규칙 | DDL 초안 작성 때 사용자 결정 |
| 5 | `cancel_yn`·`valid_yn` 판정 | 취소·무효 사용자 거절 기준을 common 로그인과 같게 | common 로그인 코드 읽기 |
| 6 | 게이트웨이 전용 오류 코드 체계 | starter `ErrorInfo`에 없음 | 모듈 CLAUDE.md에 표로 정의 |

## 10. 표준과 다른 점 (사용자 승인 대상)

- 루트 `CLAUDE.md` 6절: 새 모듈은 샘플(`bond_market_making_order`) 형태를 따르고, 다르면 구현 전에 사유 보고 → 승인된 예외는 모듈 `CLAUDE.md`에 적음
- 선례: `algorithm_matching_engine`(WebFlux, starter 미사용), `exture`(WebFlux + Thymeleaf 내장 화면, starter 미사용)

| 항목 | 표준 | 게이트웨이 | 사유 |
|---|---|---|---|
| 실행 방식 | Spring MVC | Spring Cloud Gateway (WebFlux판 또는 Server MVC판, 결정 전) | 모든 요청이 지나는 전달·검사 위주 모듈 |
| starter | 사용 | 사용 안 함 | starter는 MVC 전용(`HandlerInterceptor`·`WebMvcConfigurer`) + JPA·Kafka·Feign 자동 설정 포함. starter 커밋 = 게이트웨이 재배포. 약속(헤더·봉투·로그·CORS)은 이 문서 0절대로 직접 맞춤 |
| DB 접근 | Hibernate JPA | 결정 전 (WebFlux면 R2DBC) | 이벤트 루프에서 JDBC 블로킹 금지 |
| 모듈 분리 | command / query 분리 | 한 모듈 | 관리 데이터가 작고 게이트웨이 본체와 같은 표를 읽음 |
| 화면 | tradegene-web | Thymeleaf 내장 (1/8까지) | exture 선례, 기존 화면 변경 없음 |
| Feign | 사용 | 사용 안 함 (WebClient) | 동기 호출 |

## 11. WebFlux판 vs Server MVC판 결정에 쓸 사실

- starter를 쓰지 않는다는 점은 두 판 모두 같음
  - Server MVC판이라도 starter를 넣으면 `WebInterceptor`가 외부 헤더를 Sanitize 전에 WorkContext에 넣고, JPA·Kafka 자동 설정이 따라옴
- Java 17 → 가상 스레드 없음 → Server MVC판은 요청당 스레드 1개(Tomcat 기본 최대 200)
- 기존 선례: WebFlux 모듈 2개(매칭엔진·exture) → WebFlux판도 저장소 안에서 처음은 아님
- 학습·이력 관점: 설계 문서는 WebFlux판 기준(블로킹 감시·BlockHound 검증 시나리오가 WebFlux 전제)
- → 결정은 다음 단계에서 따로 정리
