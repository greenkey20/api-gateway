# 패턴 카드 (PAT-###)

- 패턴 하나 = 카드 하나: 사실 · 근거 · 예시 · 적용 · 이유 · 사용 범위. 긴 설명은 "상세" 문서
- 이슈·커밋·리뷰에서 `PAT-###`으로 가리킴. 번호는 바꾸지 않음 (폐기하면 "폐기"로 표시)
- 적용: **적용**(REUSE, 그대로) · **부분 적용**(ADAPT, 바꿔서) · **미적용**(AVOID) · **조사**(INVESTIGATE, 근거 부족)
- 등급: README 1절 (VERIFIED-SRC · VERIFIED-RUN · REPORTED · INFERRED · UNCONFIRMED · [제안])
- 전제: 게이트웨이 = `/app/api-gateway` 아래 독립 애플리케이션, WebFlux, starter 미사용. starter·다른 MSA 변경을 전제로 하지 않음
- 예시 코드는 짧게 줄인 발췌. 쓰기 전에 원본 줄을 다시 확인

## 목록

| ID | 패턴 | 적용 | 상세 |
|---|---|---|---|
| PAT-001 | 공통 응답 형식 `ApiResponse` | 적용 (직접 구현) | http-trace.md 2절 |
| PAT-002 | 오류 본문 `ErrorDto`·`ErrorInfo` 코드 | 부분 적용 | http-trace.md 2절 |
| PAT-003 | 성공 DTO snake_case | 적용 | api-conventions.md 3절 |
| PAT-004 | 신원·추적 헤더 읽기 (`WebInterceptor`·`WorkContext`) | 부분 적용 | http-trace.md 1절 |
| PAT-005 | 하위 호출 헤더 전파 (Feign·Kafka) | 적용 (계약만) | http-trace.md 1절, kafka.md |
| PAT-006 | CORS | 적용 | http-trace.md 1절 |
| PAT-007 | 로그 한 줄 형식·logger별 레벨 | 적용 | monitoring.md 1절 |
| PAT-008 | 컨트롤러 인자·결과 AOP 로그 | 승인된 예외 | monitoring.md 2절 |
| PAT-009 | 지표·헬스 경로 | 적용 | monitoring.md 3절 |
| PAT-010 | 관리 API 이름·논리 삭제 | 적용 | api-conventions.md 2절 |
| PAT-011 | `scroll` keyset 조회 | 적용 | api-conventions.md 3절 |
| PAT-012 | 계층·이름 규칙 | 부분 적용 | api-conventions.md 1절 |
| PAT-013 | 입력 검증 (DomainService `_check…`) | 적용 | api-conventions.md 4절 |
| PAT-014 | 트랜잭션 위치 | 적용 | api-conventions.md 4절 |
| PAT-015 | 등록/수정 기록 칸 `BaseEntity` | 부분 적용 | persistence.md 3절 |
| PAT-016 | 표 이름·키 | 적용 | persistence.md 2절 |
| PAT-017 | Redis 직렬화·키 이름 | 부분 적용 | redis.md |
| PAT-018 | Redis Pub/Sub | 선례 없음 (게이트웨이가 처음, ADR-040) | redis.md 3절 |
| PAT-019 | common JWT (발급·쿠키) | 적용 (형식 해석) | auth.md 1.2·2절 |
| PAT-020 | auth JWT (발급·쿠키) | 적용 (형식 해석) | auth.md 1.3·2절 |
| PAT-021 | 기존 JWT 검증 필터 | 미적용 | auth.md 1.4 |
| PAT-022 | 사용자 조회 `detail-all` | 부분 적용 | auth.md 1.5 |
| PAT-023 | Thymeleaf 화면·경로 앞부분 처리 | 적용 | admin-ui.md 1·2절 |
| PAT-024 | exture 관리 API 형식 | 미적용 | admin-ui.md 4절 |
| PAT-025 | starter 자동 설정 | 미적용 | http-trace.md 3절 |
| PAT-026 | 이름 규칙·HTTPRoute | 적용 | repository-overview.md 5절 |
| PAT-027 | helm env·DB 접속 전달 | 적용 | repository-overview.md 5절 |
| PAT-028 | actuator `restart` 노출 | 적용 (노출은 `prometheus,health`만) | monitoring.md 3절 |
| PAT-029 | 소스 작성 관례 (설정 파일·들여쓰기·빈 패키지) | 적용 | 이 문서 PAT-029 |
| PAT-030 | lombok 의존 선언 | 적용 | code-conventions.md 2절 |
| PAT-031 | DTO 모양 (`@Data` 클래스) | 적용 | code-conventions.md 3.2 |
| PAT-032 | DTO 이름·위치 | 적용 | code-conventions.md 3.2 |
| PAT-033 | Controller 모양 | 부분 적용 | code-conventions.md 3.1 |
| PAT-034 | 포트 인터페이스·메서드 이름 | 부분 적용 | code-conventions.md 3.3 |
| PAT-035 | 서비스 클래스 모양 | 적용 | code-conventions.md 3.4 |
| PAT-036 | 업무 정합성 검증 `_valid…` | 적용 | code-conventions.md 3.4 |
| PAT-037 | 오류 enum·예외·`ErrorDto` 모양 | 적용 | code-conventions.md 3.5·3.6 |
| PAT-038 | 코드 상수 클래스 `Code` | 적용 | code-conventions.md 3.5 |
| PAT-039 | 엔티티 모양 | 부분 적용 | code-conventions.md 3.5 |
| PAT-040 | 어댑터 구현 클래스 | 부분 적용 | code-conventions.md 3.7 |
| PAT-041 | 설정 클래스 | 적용 | code-conventions.md 3.8 |
| PAT-042 | logger (`@Slf4j`) | 적용 | code-conventions.md 3.9 |
| PAT-043 | 주석·import·공백 | 적용 | code-conventions.md 3.10 |
| PAT-044 | 테스트 작성 (모듈별 차이) | 관례 없음 | code-conventions.md 3.11 |
| PAT-045 | starter 유틸 의존 (`MapperUtil`·`@QueryString` 등) | 부분 적용 | code-conventions.md 3.1 |

## PAT-001 공통 응답 형식 `ApiResponse`

- 사실: 성공·오류 모두 `{status, content}`. `status` = `"success"`/`"error"`
- 근거: `tradegene-starter/src/main/java/com/tradegene/web/ApiResponse.java` 12~27 `success()`·`error()` (VERIFIED-SRC)
- 예시
  ```java
  public static <T> ApiResponse<T> success(T data)   // 23행
  public static <T> ApiResponse<T> error(T data)     // 27행
  return new ResponseEntity<>(ApiResponse.success(response), HttpStatus.OK); // common MenuController 36행
  ```
- 적용: 적용. starter를 쓰지 않으므로 같은 모양을 게이트웨이가 직접 만듦
- 이유: 화면·Feign(`FeignErrorDecoder`)이 이 모양을 읽음
- 사용 범위: starter 사용 모듈. 예외 = common·auth JWT 필터 401 (`ApiResponse` 없음), exture 관리 API (`ApiResponse` 없음)
- 게이트웨이 주의: 하위 서비스 응답은 감싸지 않고 그대로 전달. `ApiResponse`는 게이트웨이가 직접 만드는 응답(거절·관리 API)에만

## PAT-002 오류 본문 `ErrorDto`·`ErrorInfo`

- 사실: 오류 `content` = `{errorCode, errorMessage, extraMessage}` (camelCase). `ErrorInfo` 코드는 문자열 4자리이며 0001~0004 = 400, 9999 = 500
- 근거: `tradegene-starter/src/main/java/com/tradegene/exception/ErrorDto.java` (`@JsonNaming` 없음), `ErrorInfo.java` 15~20, `RestErrorHandler.java` 23~67 (VERIFIED-SRC)
- 예시
  ```java
  ERROR_0001("0001", "필수 입력 파라미터가 누락되었습니다.", HttpStatus.BAD_REQUEST),
  ERROR_9999("9999", "시스템 에러가 발생하였습니다.", HttpStatus.INTERNAL_SERVER_ERROR);
  ```
- 적용: 부분 적용. 칸 이름·camelCase는 그대로, 코드는 게이트웨이 전용 체계로 정의해야 함. 확인한 `ErrorInfo`에는 401·403·404·429·503·504용 코드가 없음
- 이유: starter `ErrorInfo`에 코드를 더하면 starter 변경 = 전 모듈 재배포
- 사용 범위: starter 사용 모듈. 예외 = common·auth JWT 필터가 HTTP 401에 `ERROR_9999` 코드와 단독 `ErrorDto`(`ApiResponse` 없음)를 반환 (`common/.../JwtAuthenticationFilter.java` 131행, `auth/.../JwtAuthenticationFilter.java` 86행; `auth.md` 2절)
- 게이트웨이 결정 (2026-12-14 사용자 승인): starter와 분리한 4자리 숫자 코드 `1001`~`1006`을 401·403·404·429·503·504에 각각 배정
- 게이트웨이 결정 보완 (2026-12-14 사용자 승인, ADR-014·#29): 범용 오류는 starter 값을 같은 뜻으로 재사용 (`0001`·`0002`·`0003` = 400, `9999` = 500, `ErrorInfo`는 고치지 않음). 업무 규칙 위반은 `0002` (12/26 고침). 게이트웨이 고유 상황은 1xxx (`1008` 정책 미적재·DB 불가 503 등). `extraMessage`는 starter와 같게 `DomainException`은 `문구 - 추가`(ADR-019), 그 밖 예외도 `ex.getMessage()`(ADR-020)
- 게이트웨이 결정 보완 (2026-12-16 사용자 결정, ADR-017·P2-2): 프레임워크가 거절한 404 외 4xx(405·415 등)는 원래 상태 + 게이트웨이 코드 `1009`, `extraMessage` = `1009` 문구 (ADR-019, 거절 사유 원문 없음), WARN 한 줄. 본문을 읽지 못한 것은 starter와 같게 `0003`, 필수 질의 파라미터가 없으면 `0001` (ADR-017)
- 추가 사실 (VERIFIED-SRC, #29 조사): `RestErrorHandler`는 `HttpMessageNotReadableException`·`MethodArgumentTypeMismatchException` → `0003`, `MissingServletRequestParameterException` → `0001`, 그 밖의 `Exception` → `9999`이며 `extraMessage` = `ex.getMessage()`. 참고 모듈(`bond_market_making_order`·`risk_management`)에 409·중복 등록 처리 선례 없음, 업무 규칙 위반 = `ERROR_0002`(400). 화면 `tradegene-web/src/api/common/handler.ts` 42~50은 `errorCode`로 분기하지 않고 그대로 넘김

## PAT-003 성공 DTO snake_case

- 사실: 요청·응답 DTO마다 `@JsonNaming(SnakeCaseStrategy)`
- 근거: 파일 수 common 136 · common_query 79 · risk_management 64 · rule 50 · rule_query 37 · bond_market_making_order 23 (VERIFIED-SRC, 6개 모듈 집계)
- 예시
  ```java
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public class UserDetailAllResponse {   // common_query 9~10행
  ```
- 적용: 적용 (관리 API DTO)
- 이유: 화면 기대 형식, 이후 tradegene-web 편입 비용 최소
- 사용 범위: 6개 모듈 확인. 예외 = `ErrorDto`

## PAT-004 신원·추적 헤더 읽기

- 사실: 하위 MVC 모듈은 `trace_id`·`user_id`·`entity_id`·`portfolio_id`·`employee_number`를 읽어 ThreadLocal `WorkContext`·MDC에 둠. `trace_id`가 비면 UUID 생성, 있으면 형식 검사 없이 그대로. 숫자 헤더는 숫자가 아니면 0
- 근거: `tradegene-starter/…/interceptor/WebInterceptor.java` 18~43·47~54, `context/WorkContextHolder.java` 5 (VERIFIED-SRC)
- 예시
  ```java
  String traceId = request.getHeader("trace_id");          // 20행
  workContext.setUserId(NumberUtils.toLong(userId));       // 37행
  ```
- 적용: 부분 적용
  - 헤더 이름·숫자 문자열 = 그대로 (하위 계약)
  - `user_id`·`employee_number`는 검증 값으로 교체, `trace_id`는 게이트웨이 UUID로 덮어씀 [제안·결정됨: 모듈 CLAUDE.md 3·4절]
  - ThreadLocal·MDC 방식 = 미적용 (WebFlux)
- 이유: 하위가 헤더 값을 검증 없이 믿음 → 게이트웨이가 신뢰 경계
- 사용 범위: starter 사용 MVC 모듈 42개. 화면은 `trace_id`를 보내지 않음 (auth.md 1.1)

## PAT-005 하위 호출 헤더 전파

- 사실: Feign은 같은 5개 + `saga_name`을 HTTP 헤더로, Kafka는 camelCase(`traceId` 등)로 보냄
- 근거: `FeignInterceptor.java` 10~16, `KafkaProducerInterceptor.java` 34~40 (VERIFIED-SRC)
- 예시
  ```java
  requestTemplate.header("trace_id", WorkContextUtil.getTraceId());   // FeignInterceptor 11행
  record.headers().add("traceId", traceId.getBytes());               // KafkaProducerInterceptor 35행
  ```
- 적용: 적용 (계약만). 게이트웨이는 HTTP 헤더 이름만 맞추면 하위가 Feign·Kafka로 이어 줌
- 이유: `trace_id` 하나로 Loki에서 하위 로그까지 검색
- 사용 범위: starter 사용 모듈

## PAT-006 CORS

- 사실: `/**`, `allowedOriginPatterns("*")`, GET·POST, 모든 헤더, credentials 허용
- 근거: `tradegene-starter/…/autoconfigure/WebMvcAutoConfiguration.java` 36~39 (VERIFIED-SRC)
- 적용: GET·POST, 모든 헤더, credentials는 같게 + 하위 응답의 CORS 헤더 중복 제거 (ADR-016). 허용 주소는 다르게: 설정에 적은 화면 주소만 (ADR-038)
- 이유: 화면 axios `withCredentials`

## PAT-007 로그 한 줄 형식·logger별 레벨

- 사실: `%d{…,Asia/Seoul}%micros [%level] [%X{traceId}] [%thread] %msg%n`, logger별 환경 변수 레벨 (`SQL_LOG_LEVEL`·`KAFKA_LOG_LEVEL`·`IO_LOG_LEVEL`·`LOG_LEVEL`)
- 근거: `tradegene-starter/src/main/resources/logback-spring.xml` 11·18·28~49, helm deployment env `ERROR` 고정 (VERIFIED-SRC)
- 적용: 적용. 접근 로그 전용 logger `access-log`만 INFO로 고정 (P3-5)
- 이유: Loki 검색 방식 유지, helm이 `LOG_LEVEL=ERROR`라 접근 로그는 따로 열어야 함
- 사용 범위: starter 모듈 + WebFlux 2개(형식만, MDC 채우는 코드 없음)

## PAT-008 컨트롤러 인자·결과 AOP 로그

- 사실: 모든 `@RestController` 인자·결과를 INFO, 예외 때 인자를 ERROR로 기록
- 근거: `tradegene-starter/…/aop/RestControllerAop.java` 21~46 (VERIFIED-SRC)
- 적용: 승인된 예외 (ADR-018 4-3절). 두지 않음
- 이유: 비밀번호와 토큰이 든 요청과 응답 본문을 기록하지 않음

## PAT-009 지표·헬스 경로

- 사실: `management.endpoints.web.base-path=/metrics`, `exposure.include=prometheus,health`, 태그 `application`, 프로브 `/metrics/health/readiness`·`liveness`
- 근거: `bond_market_making_order/src/main/resources/application-dev.properties` 21~23, helm exture deployment 24~28·122~144 (VERIFIED-SRC, 12/15 줄 번호 정정)
- 설정 위치 차이: bond·risk = dev·prod·test 프로필 파일에만, `probes.enabled` 없음 / 매칭엔진 = 기본 파일 + `probes.enabled=true`. 배포 템플릿 startupProbe도 readiness 경로를 씀 (monitoring.md 3절)
- 적용: 적용
- 이유: 기존 Prometheus 수집·프로브 설정 그대로

## PAT-010 관리 API 이름·논리 삭제

- 사실: `POST /api/<자원>/register·modify·cancel`(`@RequestBody`), `GET /api/<자원>/scroll·detail…`. 삭제 = `cancel_yn` 논리 삭제. PUT·DELETE·PATCH 0건
- 근거: 전 모듈 매핑 집계 POST 488 / GET 737, `common/…/adapter/web/MenuController.java` 22~63, `MenuDomainService.java` 43·84 (VERIFIED-SRC)
- 예시
  ```java
  @PostMapping("/register")                                   // MenuController 22행
  menuReader.findByMenuUrlAndCancelYn(input.getMenuUrl(), Code.NO);   // MenuDomainService 43행
  ```
- 적용: 적용
- 이유: 이후 화면 편입 비용 최소, 운영자 익숙

## PAT-011 `scroll` keyset 조회

- 사실: 요청의 마지막 키보다 큰 행을 키 오름차순으로 `page_size + 1`건 읽고 `has_next` 판정
- 근거: `common_query/…/database/UserQueryReaderImpl.java` 29~70·106~108 (VERIFIED-SRC)
- 예시
  ```java
  .where(user.cancelYn.eq(Code.NO), …, _nextKey(input.getLastUserId()))
  .orderBy(user.userId.asc())
  .limit(pageable.getPageSize() + 1)
  // _nextKey: user.userId.gt(lastUserId)
  ```
- 적용: 적용 (R2DBC 여부와 무관하게 같은 계약: `last_<키>` 요청, `has_next` 응답). 구현 = `ApiQueryReaderImpl`
- 사용 범위: 4개 조회 모듈에서 keyset 꼴 20개 파일, offset 0건. 6개 조회기 방식 UNCONFIRMED (Q23)

## PAT-012 계층·이름 규칙

- 사실: controller → UseCase(`ports/in`) → application service → DomainService → Reader/Store(`ports/out`) → adapter. 이름 `…UseCaseInput/Output`·`…DomainServiceInput/Output`·`…Reader/Store(Impl)`, 변환은 `_set…` private 메서드
- 근거: `common/…/adapter/web/MenuController.java` 22~63, 루트 `CLAUDE.md` 12절 (VERIFIED-SRC)
- 적용: 부분 적용. 뼈대·이름은 그대로, 반환형은 `Mono`/`Flux`
- 이름 보충 (VERIFIED-SRC, 12/16 C-8): 포트·어댑터 `…Client/ClientImpl`·`…Producer/ProducerImpl`·`…Consumer`·`…Repository`·`…QueryReader(Impl)`도 씀 → 계층별 이름 전체 = code-conventions.md 3절, ArchUnit 이름 규칙
- 사용 범위: 표준 MSA. 예외 = `exture` 자체 구조
- 실제 의존 (VERIFIED-SRC, 12/15 추가): domain service가 `application.dto`를 import함 — risk `ContractDomainService.java` 5~6 (Reader 포트 입출력 DTO가 `application/dto`, `ports/out/ContractQueryReader.java` 10), bond `BondMarketMakingOrderDomainService.java` 3~5. bond는 `infrastructure.adapter.dto`까지 import(10~11) → 문서상 방향 위반. 게이트웨이는 domain → `application.dto` 허용, infrastructure 금지로 정함 (ADR-015)

## PAT-013 입력 검증

- 사실: `@Valid`·`@Validated` 0건. DomainService `_check…Input()`이 `DomainException(ErrorInfo.ERROR_0001, "<칸>")`
- 근거: 6개 모듈 집계, `common_query/…/domain/service/UserDomainService.java` 221~228 (VERIFIED-SRC)
- 예시
  ```java
  if (CommonUtil.isNullOrZero(domainServiceInput.getUserId())) {
      throw new DomainException(ErrorInfo.ERROR_0001, "사용자ID");
  }
  ```
- 적용: 적용 (Bean Validation을 들이면 표준과 다른 점으로 보고 필요)

## PAT-014 트랜잭션 위치

- 사실: `@Transactional`은 application service에 둠, 조회는 `readOnly = true`. 예외 = common `UserDomainService`의 `REQUIRES_NEW` 3곳(로그인 실패 기록용, INFERRED)
- 근거: common application 17 파일 / domain 1, `common_query/…/application/service/UserService.java` 53 (VERIFIED-SRC)
- 적용: 적용. application service 메서드에 `@Transactional` (하나은행 123/148, 산업은행 163/176). `Mono`를 돌려주는 메서드에서도 됨 (VERIFIED-RUN, `ApiTransactionTest`, ADR-002). 참고 모듈의 "트랜잭션 안에서 Feign·Kafka 호출"(bond `BondMarketMakingOrderService.java:61·94·100`, VERIFIED-SRC)은 따르지 않음 → 커밋 뒤 신호 발행 [제안]

## PAT-015 등록/수정 기록 칸 `BaseEntity`

- 사실: `created_by`·`created_at`·`last_modified_by`·`last_modified_at`. 작성자 = `WorkContext.employeeNumber`, 없으면 `"unknown"`
- 근거: `tradegene-starter/…/base/BaseEntity.java` 24~27·29~59 (VERIFIED-SRC)
- 예시
  ```java
  createdBy = workContext.getEmployeeNumber();   // 38행
  createdAt = LocalDateTime.now();               // 42행
  ```
- 적용: 부분 적용. 게이트웨이의 `base/BaseEntity`를 상속함. 칸 4개는 그대로, 채우는 방식은 Spring Data의 Auditing 기능과 Reactor Context (ADR-002, 다른 점은 persistence.md 3절)
  - 검증된 로그인 아이디가 없으면 `"unknown"`을 넣지 않고 거절 (루트 대체값 금지)
- 이유: 하위 업무 데이터의 작성자 = 게이트웨이가 넣는 `employee_number` → 신원 교체가 등록자와 수정자 기록의 정확성에 직접 영향 (INFERRED)

## PAT-016 표 이름·키

- 사실: 코드 매핑은 복수형 snake_case 표 이름, 스키마는 `@Table`에 적지 않음, 키는 `GenerationType.IDENTITY`. 팀 DDL은 `CREATE TABLE IF NOT EXISTS <schema>.<table>`, PostgreSQL identity, 인덱스 `*_ix01`·`*_ux01`, `COMMENT ON TABLE/COLUMN` 형식을 사용함. 확인한 0.etc DDL의 schema-qualified CREATE·ALTER·INDEX 대상 590건은 `trg`였음 (확인됨(소스), 2026-12-14 SQL 조사)
- 근거: `common/…/domain/model/Menu.java` 9~12 `@Table(name = "menus")`; `0.etc/DDL 신청 은행 내부/DDL_20261113_26(algo_schedules 판정 스케줄 테이블 추가).sql`; `0.etc/DDL 신청 은행 내부/DDL_20261115_41(algorithm_product_logs 영업일 이력 테이블 추가).sql` (확인됨(소스)). 예외 표명 `business_open_close`
- DDL 관례: 등록/수정 기록 칸 `created_by varchar(20)`·`created_at timestamp`·`last_modified_by varchar(20)`·`last_modified_at timestamp` 반복. 확인한 기준 파일은 대부분 컬럼의 `NULL`·`NOT NULL`을 생략하고, 예외적으로 일부 설정 표에만 `NOT NULL`을 명시함. 0.etc SQL에서 FK·CHECK는 검색되지 않음 (확인됨(소스), 2026-12-14)
- 적용: 게이트웨이 DDL은 팀 관례를 우선해 컬럼 `NULL`·`NOT NULL`·`CHECK` 및 FK를 두지 않음. 필수값과 `cancel_yn='N'`은 관리 API의 도메인 서비스(`ApiDomainService`)가 보장함 (`ApiManagementTest`로 확인, 저장소는 검사하지 않음). 활성 행 partial UNIQUE 인덱스는 사용자 결정으로 유지. 기존 DDL은 `trg` 중심이나 독립 모듈 스키마명은 사용자 결정 `tagw`; 기존 엔티티와 달리 `@Table`에 `tagw.`을 직접 적음 (ADR-002 U10)

## PAT-017 Redis 직렬화·키 이름

- 사실: 키 String, 값 `GenericJackson2JsonRedisSerializer`(ISO 날짜). 키 이름 `<종류>:<대상>`. TTL은 `redisTemplate.expire(key, …)`로 정함 (산업은행 `data_management`의 `KrxMarketExecutionCandleCacheStoreImpl` 23, 29행)
- 근거: `tradegene-starter/…/autoconfigure/RedisAutoConfiguration.java` 16~38, redis.md 2절 (VERIFIED-SRC)
- 적용: 부분 적용. reactive 클라이언트로 같은 직렬화, 게이트웨이 접두 키 [제안]

## PAT-018 Redis Pub/Sub

- 사실: 저장소에 Redis Pub/Sub 사용처 없음 (websocket의 `convertAndSend`는 STOMP)
- 근거: 검색 0건, `websocket/…/MessagePublisherImpl.java` 9·16·27 (VERIFIED-SRC)
- 적용: 게이트웨이가 처음 만듦. 클래스 모양은 Kafka의 `…Producer`, `…ProducerImpl`, `…Consumer`를 따르고 주기적 재적재를 함께 둠 (ADR-040)

## PAT-019 common JWT

- 사실: HS512(키 길이로 선택), `sub` = 사번, 클레임 `userId`(문자열)·`roles`(roleId 1개), `iss` 없음, 1시간 코드 상수, `kid` 고정. 쿠키 `test_token` (HttpOnly·Secure·SameSite=None). 본문에 토큰 없음
- 근거: `common/…/domain/service/UserDomainService.java` 750~753, `infrastructure/security/JwtProvider.java` 17·24·27~37, `adapter/web/UserController.java` 580~591 (VERIFIED-SRC) + REPORTED (12/11 사용자 토큰 확인)
- 예시
  ```java
  claims.put("roles", user.getRoleId().toString());
  claims.put("userId", user.getUserId().toString());
  String token = jwtProvider.generateToken(user.getUserDefinedField(), claims);
  ```
- 적용: 적용 (토큰 형식 해석·발급처 판별 규칙)
- 주의: 운영 키·클레임이 같다고 가정하지 않음 (Q1)

## PAT-020 auth JWT

- 사실: HS256 명시, `sub` = userId, `iss` = 코드 고정 상수(`jwt.issuer` 설정 미사용), 유효시간 `jwt.access-exp-ms`, 사번·역할 없음. 쿠키 `jwt_token` (HttpOnly·Secure 없음·Lax)
- 근거: `auth/…/infrastructure/security/JwtProvider.java` 20~43, `adapter/web/UserController.java` 288~298 (VERIFIED-SRC) + REPORTED (12/11)
- 적용: 적용 (형식 해석). 사번·역할은 PAT-022로 보강
- 발급처 판별: `iss` 유무 + 알고리즘. `kid`는 같아서 못 씀 [제안]

## PAT-021 기존 JWT 검증 필터

- 사실: 두 필터 모두 서블릿 `OncePerRequestFilter`. common = Bearer→쿠키, 실패 401(`ApiResponse` 없음). auth = 쿠키만, 실패 통과. 두 모듈 `permitAll("/**")`
- 근거: auth.md 1.4 (VERIFIED-SRC)
- 적용: 미적용
- 이유: 서블릿 전용, 실패 처리 불일치, fail closed가 아님

## PAT-022 사용자 조회 `detail-all`

- 사실: `GET /api/user/detail-all?user_id=`, 단일 객체 (사번 `user_defined_field`, `role_id`, `cancel_yn`·`valid_yn`, 조직·포트폴리오 1개). **취소·비활성 사용자도 응답함.** 내부에서 portfolio-query를 Feign 동기 호출
- 근거: `common_query/…/domain/service/UserDomainService.java` 91~115·136~, `UserReaderImpl.java` 15~16, `UserDetailAllResponse.java` 9~73 (VERIFIED-SRC). 실패 시 응답(500 등)은 INFERRED
- 예시
  ```java
  User user = userReader.findByUserId(input.getUserId());       // cancel_yn·valid_yn 조건 없음
  Role role = roleReader.findByRoleId(user.getRoleId());          // user null이면 NPE
  PortfolioDetailUserUseResponse portfolioResponse = portfolioQueryClient.detailUserUse(...).getContent();
  ```
- 적용: 부분 적용
  - 응답의 `cancel_yn` N·`valid_yn` Y를 게이트웨이가 확인 [제안]
  - 짧은 TTL 캐시·타임아웃·실패 시 거절 [결정됨: 작업 일지 12/11]
  - "사용자 없음"과 "시스템 오류"가 모두 500일 수 있음 → 게이트웨이 오류 코드는 하나로, 로그에서 구분 [제안]

## PAT-023 Thymeleaf 화면·경로 앞부분 처리

- 사실: `@Controller`가 템플릿 이름 반환, `server.forward-headers-strategy=framework` + `th:href="@{…}"` → `/app/<이름>` 아래에서 링크 유지
- 근거: `algorithm_matching_engine/…/adapter/web/MyPageRouter.java` 23~, 하나은행 저장소 `eugene_derivative_interface`의 `application-kprod.properties` 26 (VERIFIED-SRC), exture 화면 경로 유지 (REPORTED 12/11 사용자 확인)
- 적용: 적용. 화면 인증 없음은 미적용 → 자체 로그인 [제안]

## PAT-024 exture 관리 API 형식

- 사실: REST 경로 변수, `ApiResponse` 없이 `Mono<객체>`·`List<Map>` 반환, Quartz 동기 호출, 인증 없음
- 근거: `exture/…/channel/external/ChannelController.java` 19~63, `batch/BatchController.java` 13~180 (VERIFIED-SRC)
- 적용: 미적용
- 이유: 저장소 관리 API 관례(PAT-010)와 다르고, 이벤트 루프 블로킹(INFERRED)·인증 부재

## PAT-025 starter 자동 설정

- 사실: 서블릿 전용 빈(`WebInterceptor`·`ForwardedHeaderFilter`), `ExceptionAutoConfiguration`이 조건 없이 `KafkaProducerUtil` 요구
- 근거: `WebAutoConfiguration.java` 14~39, `ExceptionAutoConfiguration.java` 9~12 (VERIFIED-SRC). WebFlux에서 기동 실패는 INFERRED (Q15)
- 적용: 미적용 (PAT-001·002·004·007을 직접 맞춤)

## PAT-026 이름 규칙·HTTPRoute

- 사실: 폴더 snake_case = jar 이름, 배포 이름 = `_`→`-`, `spring.application.name` kebab-case. HTTPRoute `PathPrefix /app/<이름>` → `ReplacePrefixMatch /` + `X-Forwarded-Prefix`, 포트 8000
- 근거: `exture/Jenkinsfile` 8, `k8s/helm/tradegene/tradegene-woori/templates/exture/httproute.yaml` 7~31 (VERIFIED-SRC)
- 적용: 적용 (`api_gateway` → `api-gateway`, `/app/api-gateway`)

## PAT-027 helm env·DB 접속 전달

- 사실: env `SPRING_PROFILES_ACTIVE`, 로그 레벨 4개 `ERROR` 고정, `DB_URL`·`DB_USER`·`DB_PASSWORD`(Secret 또는 values `plain`), `KAFKA_SERVERS`, `REDIS_HOST`·`REDIS_PORT`. dev 차트 6개 모두 `plain`. JWT 키용 칸 없음
- 근거: `templates/exture/deployment.yaml` 66~109, values-dev 키 구조 (VERIFIED-SRC, 값은 읽지 않음)
- 적용: 적용. 같은 env 이름을 쓰고, 서명 키는 기존처럼 프로필 설정 파일에 둠 (ADR-029)

## PAT-028 actuator `restart` 노출

- 사실: 매칭엔진 `management.endpoint.restart.access=unrestricted`, 노출 목록에 `restart,loggers` 포함
- 근거: `algorithm_matching_engine`의 기본 설정 파일 (VERIFIED-SRC). 사실만 적은 것이고 참고 대상이 아님
- 적용: 매칭엔진만의 설정이라 따르지 않고, 기존 서비스와 같게 `prometheus,health`만 노출함 (설정 파일 하나은행 58개, 산업은행 50개가 모두 같음)

## PAT-029 소스 작성 관례 (설정 파일·들여쓰기·빈 패키지)

- 사실 (VERIFIED-SRC, 12/15 조회)
  - 설정 파일 = `.properties`. 7개 모듈 조회 중 6개(`risk_management`·`bond_market_making_order`·`common`·`rule`·`data_management`·`algorithm_matching_engine`)가 properties, `exture`만 yml
  - 파일 배치: `application.properties` = 로컬(서비스 이름·로컬 포트, `management.*` 없음), `application-dev`·`-prod`·`-test.properties` = 환경별 전체 사본(`management.endpoints.web.base-path`·`exposure.include`·`metrics.tags.application`, `server.port=8000`). 절 주석은 `# database`·`# port`·`# Actuator`처럼 한 단어
  - Java 들여쓰기 공백 4칸, 진입점 `<모듈>Application`에 주석 없음 (`RiskManagementApplication.java`)
  - `package-info.java`를 쓰는 모듈 없음 (저장소 전체 0건). 빈 패키지 폴더를 미리 두지 않음
  - 모듈 폴더 구성: `Dockerfile`·`Jenkinsfile`·`build.gradle`·`settings.gradle`·gradlew·`gradle/`·`src`. README는 `exture`만
  - `build.gradle` 들여쓰기: `risk_management` 공백 4칸, `bond_market_making_order` 탭 (12/16 정정, C-8 조사). gradlew·wrapper 파일은 모듈 간 동일
- 근거: `risk_management/src/main/resources/application*.properties`, `risk_management/src/main/java/com/tradegene/risk_management/RiskManagementApplication.java`, `exture/src/main/resources/application*.yml`
- 적용: 적용 (12/15, 사용자 지적 뒤 yml → properties, `package-info.java` 16개 삭제, 탭 → 공백 4칸). 팀과 다른 점 3개: ① 기본 `application.properties`에도 `management.*` (로컬 테스트·`bootRun`에서 헬스·지표 경로 확인용) ② 모든 파일에 `management.endpoint.health.probes.enabled=true` (팀은 없음, 쿠버네티스 밖 로컬에서도 readiness·liveness 경로를 열기 위함) ③ 기본 파일 로컬 포트도 8000 (팀은 모듈마다 다른 로컬 포트, P2-1 D4 사용자 결정). README·`guide/`는 사용자 결정(인계 문서)으로 둠. `application-prod.properties`는 `.gitignore`(운영 설정) 때문에 Git에는 없고 SVN에만 있음

## PAT-030 lombok 의존 선언

- 사실: `configurations { compileOnly { extendsFrom annotationProcessor } }` + `compileOnly`·`annotationProcessor 'org.projectlombok:lombok'`, 버전은 Boot 관리
- 근거: `bond_market_making_order/build.gradle` 16~20·61~63, `risk_management/build.gradle` 16~20·63~65 (VERIFIED-SRC)
- 적용: 적용. 테스트용 lombok 선언은 넣지 않음 (BM과 RM에 없음)
- 이유: 두 모듈 lombok 사용 파일 423개, DTO·서비스 모양이 lombok 전제

## PAT-031 DTO 모양

- 사실: DTO = `@Data` 클래스. record·`@Builder`·정적 팩토리·직접 getter 0건. 목록은 중첩 `public static class Row`
- 근거: code-conventions.md 3.2 (VERIFIED-SRC)
- 적용: 적용. record 금지는 ArchUnit, 나머지는 reviewer. 예외 = `ApiResponse.success/error` (starter 모양)
- 사용 범위: 표준 MSA. record를 쓰는 파일은 하나은행 0개, 산업은행 0개 → 게이트웨이도 쓰지 않음

## PAT-032 DTO 이름·위치

- 사실: adapter.dto `…Request/Response/ConsumerDto`, application.dto `…UseCaseInput/Output`·`…ProducerDto`·하위 호출 `…Response`·`…QueryReaderInput/Output`, domain.dto `…DomainServiceInput/Output`
- 근거: code-conventions.md 3.2 (VERIFIED-SRC). `…ConsumerDto` 위치는 BM `application/dto`·RM `adapter/dto`로 다름
- 적용: 적용 (ArchUnit 이름 규칙). `…ConsumerDto` = `adapter/dto`

## PAT-033 Controller 모양

- 사실: `@RestController @RequiredArgsConstructor @RequestMapping`, `private final XxxUseCase`, `ResponseEntity<ApiResponse<…>>`, 변환 `_set…`, 구역 주석
- 근거: code-conventions.md 3.1 (VERIFIED-SRC)
- 적용: 부분 적용. 반환 `Mono<…>`. DTO 복사는 `MapperUtil` (PAT-045). `@QueryString`은 MVC 전용이라 같은 이름의 애너테이션과 WebFlux용 리졸버를 만듦 (`web/QueryStringArgumentResolver`)

## PAT-034 포트 인터페이스·메서드 이름

- 사실: in `XxxUseCase` 동사 메서드, out Reader `find…/exists…`·Store `save`·Client `detail…`·Producer `pub…`
- 근거: code-conventions.md 3.3 (VERIFIED-SRC)
- 적용: 부분 적용. 반환 `Mono`/`Flux`, 없으면 빈 Mono (null 금지). 포트 = 인터페이스 (ArchUnit)

## PAT-035 서비스 클래스 모양

- 사실: `@RequiredArgsConstructor` + `private final`, `XxxService implements XxxUseCase`, DomainService 번호 구역 주석(입력값 검증~출력값 조립). 빈 애노테이션은 모듈마다 섞여 있으나 팀 규칙은 application `@Service`·domain `@Component` (REPORTED: 12/16 사용자 설명, 저장소 집계도 다수가 이 방향)
- 근거: code-conventions.md 3.4 (VERIFIED-SRC)
- 적용: 적용. 빈 애노테이션 = application `@Service`·domain `@Component` (12/16 사용자 결정), 트랜잭션 = `@Transactional` (PAT-014), 설정 값 = `@Value` 필드

## PAT-036 업무 정합성 검증 `_valid…`

- 사실: `_valid…` 메서드가 `throw new DomainException(ErrorInfo.ERROR_0002, "<문장>")`. PAT-013(`_check…Input`, `ERROR_0001`)의 짝
- 근거: `bond_market_making_order/…/domain/service/BondMarketMakingOrderDomainService.java` 385~418 (VERIFIED-SRC)
- 적용: 적용. `ERROR_0002`, 400 (ADR-014). reactive 연산자 안에서 던짐

## PAT-037 오류 enum·예외·`ErrorDto` 모양

- 사실: `@Getter enum ErrorInfo`, `ERROR_<4자리>(code, message, HttpStatus)`, `BY_CODE`·`valueOfCode`. `@Getter DomainException`(칸 `errorInfo`). `ErrorDto` = `@Setter @Getter` 칸 3개
- 근거: `tradegene-starter/…/exception/ErrorInfo.java` 13~45, `DomainException.java` 5~34, `ErrorDto.java` 6~13 (VERIFIED-SRC)
- 적용: 적용. 같은 이름의 게이트웨이 전용 클래스 (12/16 사용자 결정, starter 의존 없음). 위치 = 게이트웨이 `exception`·`web` 패키지 (starter 배치, 표준 모듈 `domain/model` = 엔티티), `DomainException` 모양·`extraMessage` = starter와 같게 (12/16 사용자 결정, ADR-019). 모양·위치는 ArchUnit

## PAT-038 코드 상수 클래스 `Code`

- 사실: `domain/code/Code.java` = `public static final String` 묶음 + 한글 주석, domain/code에 enum 없음 (오류 enum은 starter)
- 근거: BM `domain/code/Code.java` 3~130 (`final class`), RM `domain/code/Code.java` 5~30 (VERIFIED-SRC)
- 적용: 적용, `final class` [제안]

## PAT-039 엔티티 모양

- 사실: `@Data @Entity @Table extends BaseEntity`, `@Id @GeneratedValue(IDENTITY) @Column(name = "id") private Long <엔티티>Id`
- 근거: BM `domain/model/BondAutoMakingSetting.java` 9~17 (VERIFIED-SRC)
- 적용: 부분 적용. R2DBC `@Table`·`@Id`·`@Column`, 게이트웨이의 `BaseEntity` 상속 (PAT-015, ArchUnit)

## PAT-040 어댑터 구현 클래스

- 사실: `@Component @RequiredArgsConstructor XxxReaderImpl/StoreImpl implements …` + `private final XxxRepository`. proxy = `@FeignClient interface XxxClientImpl`, messaging `…ProducerImpl`·`…Consumer`
- 근거: code-conventions.md 3.7 (VERIFIED-SRC)
- 적용: 부분 적용. `R2dbcRepository`, proxy는 `@Component class XxxClientImpl`(WebClient), messaging은 이름만 (Redis)

## PAT-041 설정 클래스

- 사실: `@Configuration XxxConfig`, `@Bean` 메서드 이름 = camelCase 명사. config 패키지에 필터도 둠
- 근거: BM `config/KafkaTopicConfig.java` 8~12, common `config/SecurityConfig.java` 24~36 (VERIFIED-SRC)
- 적용: 적용. `*Config` 접미사는 강제 안 함

## PAT-042 logger

- 사실: `@Slf4j`만, `LoggerFactory` 직접 선언 0건. 메시지 = 한글 + `{}`
- 근거: BM `…/web/BondMarketMakingOrderController.java` 20, BM `adapter/database/BondMarketMakingOrderReaderImpl.java` 11 (VERIFIED-SRC)
- 적용: 적용 (reviewer). `System.out`·`java.util.logging` 금지는 ArchUnit

## PAT-043 주석·import·공백

- 사실: 구역 주석 `/* ===== */`·칸 뒤 `//` 한글 중심, Javadoc 드묾. import = 일반 패키지 → `java.*` → static, 와일드카드 사용. Java 공백 4칸
- 근거: code-conventions.md 3.10 (VERIFIED-SRC, IntelliJ 기본값이라는 판단은 INFERRED)
- 적용: 적용 (소스 검사와 reviewer). 5개 이상이면 와일드카드. Javadoc은 인계 목적의 클래스와 메서드 설명에만 쓰고, 필드와 메서드 안의 설명은 `//`로 씀 (ADR-018)

## PAT-044 테스트 작성

- 사실: BM 테스트 없음, RM = Mockito + 한글 메서드 이름, rule = 영문 이름 + 한글 `@DisplayName`
- 근거: code-conventions.md 3.11 (VERIFIED-SRC)
- 적용: 관례 없음 → 게이트웨이가 정함: 한글 메서드 이름 + 한글 `@DisplayName` (12/16)
- 사용 범위: 팀은 테스트를 SVN에 올리지 않음 → 공통 관례로 일반화하지 않음

## PAT-045 starter 유틸 의존

- 사실: 컨트롤러가 `MapperUtil.copyProperties`·`@QueryString`(starter MVC 리졸버)·`WorkContextUtil`을 씀
- 근거: BM `…/web/BondMarketMakingOrderController.java` 217·459, `tradegene-starter/…/utils/MapperUtil.java` 33~38 (예외를 삼키고 덜 채운 객체 반환) (VERIFIED-SRC)
- 적용: 부분 적용. `MapperUtil.copyProperties`는 게이트웨이 `utils`에 같은 코드로 두고 씀. 복사 오류를 넘기는 것은 대체값 금지의 예외 (ADR-018 4-3절). GET 질의는 게이트웨이의 `@QueryString`으로 받음
- 이유: `@QueryString`과 `WorkContextUtil`은 MVC와 스레드 기준이라 WebFlux에서 쓸 수 없음

## 모듈 간 차이 요약

| 관심사 | 차이 | 카드 |
|---|---|---|
| JWT | common HS512·`iss` 없음·Bearer+쿠키·실패 401 / auth HS256·`iss` 있음·쿠키만·실패 통과 | PAT-019~021 |
| 웹 스택 | MVC 42 (starter·MDC·Security 일부) / WebFlux 2 (starter·MDC·Security 없음) | PAT-025 |
| 오류 응답 | starter `ApiResponse` / JWT 필터 401·exture 관리 API는 `ApiResponse` 없음 | PAT-001·024 |
| 패키지 | 표준 뼈대 / `exture` 자체 구조 | PAT-012 |
| 토큰 유효시간 | common 코드 상수 / auth 설정 값 | PAT-019·020 |
