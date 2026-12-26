# HTTP 처리·trace_id

- 경로 약어: `starter/…` = `tradegene-starter/src/main/java/com/tradegene/…`
- 사용 범위: starter를 쓰는 MVC 실행 모듈 42개. WebFlux 2개는 해당 없음

## 1. 요청 → 하위 호출 → Kafka 흐름 (VERIFIED-SRC)

1. `starter/…/interceptor/WebInterceptor.java` `preHandle` 18~43
   - 헤더 `trace_id`·`user_id`·`entity_id`·`portfolio_id`·`employee_number`를 읽음
   - `trace_id`가 비면 `UUID.randomUUID()`, 있으면 형식 검사 없이 그대로
   - MDC `traceId`
   - `user_id`·`entity_id`·`portfolio_id`는 `NumberUtils.toLong` → 숫자가 아니면 0
2. `starter/…/context/WorkContextHolder.java` 5행: `ThreadLocal<WorkContext>`
   - `WorkContext` 칸: `traceId`·`userId`·`entityId`·`portfolioId`·`employeeNumber`·`sourceSystemCode`·`sagaName`
3. `starter/…/interceptor/FeignInterceptor.java` `apply` 10~16: 위 5개 + `saga_name`을 HTTP 헤더로 전달
4. `starter/…/interceptor/KafkaProducerInterceptor.java` `onSend` 34~40
   - Kafka 헤더 camelCase `traceId`·`userId`·`entityId`·`portfolioId`·`employeeNumber`·`sagaName` + `eventDateTime`
5. `starter/…/interceptor/KafkaConsumerInterceptor.java` 37·44·56: 없으면 새 UUID, MDC·WorkContext 설정

- 서비스끼리는 JWT를 쓰지 않음. 받은 신원 헤더를 `FeignInterceptor`가 그대로 다음 서비스로 넘김

  ```java
  requestTemplate.header("user_id", String.valueOf(WorkContextUtil.getUserId()));
  requestTemplate.header("entity_id", String.valueOf(WorkContextUtil.getEntityId()));
  requestTemplate.header("portfolio_id", String.valueOf(WorkContextUtil.getPortfolioId()));
  ```

- `entity_id`와 `portfolio_id`는 화면 코드가 세션 값으로 채움. 게이트웨이는 그대로 전달함 (`tradegene-desktop/web/src/hooks/use-api-headers.ts`)

  ```ts
  user_id: session?.user_id,
  portfolio_id: session?.portfolio_id,
  entity_id: session?.organization_id,
  employee_number: session?.username,
  ```

- 등록: `starter/…/autoconfigure/WebMvcAutoConfiguration.java` 15~44 (`addInterceptors`, CORS `/**`·`allowedOriginPatterns("*")`·GET·POST·모든 헤더·credentials)
- VERIFIED-SRC 정리는 `postHandle`에서만 (47~54), `afterCompletion`은 비어 있음 (57~59)
- INFERRED 컨트롤러 예외 때 `postHandle`이 불리지 않음 → MDC·ThreadLocal이 같은 스레드의 다음 요청에 남을 수 있음
- VERIFIED-SRC 응답 헤더로 `trace_id`를 돌려주는 코드 없음
- VERIFIED-SRC `WebAutoConfiguration` 37행 `ForwardedHeaderFilter` 빈 → MVC 모듈의 `X-Forwarded-*` 처리. 컨트롤러에서는 `X-Forwarded-For`를 읽을 수 없음 → common, auth의 로그인 이력 IP는 화면이 보내는 `HTTP_CLIENT_IP`(`appAxios.ts`)로 저장됨

## 2. 오류 처리 (VERIFIED-SRC)

- `starter/…/exception/ErrorInfo.java`

| 코드 | 이름 | HTTP |
|---|---|---|
| 0001 | `ERROR_0001` (16행) | 400 |
| 0002 | `ERROR_0002` (17행) | 400 |
| 0003 | `ERROR_0003` (18행) | 400 |
| 0004 | `ERROR_PROCESSED_MESSAGE` (19행) | 400 |
| 9999 | `ERROR_9999` (20행) | 500 |

- `starter/…/exception/RestErrorHandler.java`
  - `DomainException`(23)·`HttpMessageNotReadableException`(34)·`MethodArgumentTypeMismatchException`(47)·`MissingServletRequestParameterException`(53)·`Exception`(58)
  - → `ResponseEntity.status(...).body(ApiResponse.error(ErrorDto))`
- `starter/…/web/ApiResponse.java`: 칸 `status`("success"/"error")·`content`, 정적 `success`(23)·`error`(27)
- `starter/…/exception/ErrorDto.java`: `errorCode`·`errorMessage`·`extraMessage`, `@JsonNaming` 없음 → camelCase
- `starter/…/exception/FeignErrorDecoder.java` `decode` 21~49: 상대 오류 본문의 코드가 알려진 코드면 `DomainException`으로 복원
- 예외: common·auth JWT 필터의 401 응답은 `ErrorDto` 단독 (`ApiResponse` 없음) → auth.md 2절

## 3. starter를 WebFlux에서 쓸 수 없는 근거

- VERIFIED-SRC `WebAutoConfiguration`(13~41)은 `@ConditionalOnWebApplication`(유형 미지정)이며 서블릿용 `WebInterceptor`·`ForwardedHeaderFilter` 빈을 만듦
- VERIFIED-SRC `ExceptionAutoConfiguration`(8~15)은 조건 없이 `KafkaProducerUtil` 빈을 요구 (`KafkaAutoConfiguration` 123·128행에서 생성, 그 설정은 Kafka 클래스가 있을 때만)
- INFERRED WebFlux·Kafka 없는 애플리케이션에 starter를 넣으면 기동 실패. 기동 테스트는 안 함

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| 헤더 이름 5개·숫자 문자열 | REUSE | 하위 `WebInterceptor`가 그대로 읽음 |
| `ApiResponse`·`ErrorDto` 형식 | REUSE (형식만 직접 구현) | starter 미사용 |
| `ErrorInfo` 코드 | ADAPT | 401·403·404·429·503·504 해당 코드 없음 → 게이트웨이 전용 `1001`~`1006`·`1008`·`1009`. 범용 오류와 업무 규칙 위반은 `0001`·`0002`·`0003`·`9999` 값 재사용 (결정됨, ADR-014·ADR-017·PAT-002) |
| `RestErrorHandler` `extraMessage` = `ex.getMessage()` | REUSE | starter와 같게 예외 원문 (결정됨, ADR-020) |
| `trace_id` 형식 무검증·응답 미반환 | AVOID | 게이트웨이가 UUID 생성·덮어쓰기·응답 헤더 반환 [제안] |
| ThreadLocal·MDC 전파 | AVOID | WebFlux에 맞지 않음 → Reactor context-propagation 등 새로 [제안] |
| CORS 정책 | ADAPT | GET·POST, 모든 헤더, credentials는 같게, 허용 주소는 설정에 적은 화면만 (결정됨, ADR-038). 전역 `CorsWebFilter`로, 하위 응답의 Allow-Origin·Allow-Credentials 중복 제거 (결정됨, ADR-016). VERIFIED-RUN 중복 제거 없이는 하위 응답에서 두 헤더가 각 2개 (`CorsTest`, 12/16). VERIFIED-SRC SCG `NettyRoutingFilter`는 하위 헤더를 게이트웨이 헤더 뒤에 `addAll` |
| `X-Forwarded-Prefix` 처리 | ADAPT | WebFlux = `server.forward-headers-strategy=framework` (하나은행 저장소 `eugene_derivative_interface`의 `application-kprod.properties` 26행). 지금은 `none` (ADR-033): 쿠버네티스에서 Spring Boot 기본값이 외부 `X-Forwarded-*`를 믿음. 관리 화면(P4)에서 다시 맞춤 |
