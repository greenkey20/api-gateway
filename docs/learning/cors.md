# CORS (Cross-Origin Resource Sharing)

## 1. 정의 (Definition)

- 브라우저는 기본적으로 다른 출처(scheme·host·port 중 하나라도 다름)의 응답을 스크립트가 읽지 못하게 막음 (Same-Origin Policy)
- CORS = 서버가 응답 헤더(`Access-Control-Allow-*`)로 "이 출처는 내 응답을 읽어도 됨"을 브라우저에 알려 그 제한을 풀어 주는 규칙
- 출처: MDN "Cross-Origin Resource Sharing (CORS)", WHATWG Fetch 표준 "CORS protocol"

## 2. 왜 생겼나 (Why It Exists)

- 같은 출처 정책이 없으면 악성 사이트의 스크립트가 사용자 브라우저의 쿠키를 실어 다른 서비스를 부르고 응답까지 읽을 수 있음
- 그렇다고 모든 다른 출처 호출을 막으면 화면 주소와 API 주소가 다른 정상 구성도 막힘 → 서버가 허용 범위를 직접 밝히게 함

## 3. 작동 원리 (How It Works)

- 단순 요청 (GET 등): 브라우저가 `Origin` 헤더를 붙여 보내고, 응답의 `Access-Control-Allow-Origin`이 그 origin과 맞을 때만 스크립트에 응답을 넘김
- 사전 요청 (Preflight): 사용자 정의 헤더(예 `user_id`)나 특정 메서드를 쓰면 브라우저가 먼저 `OPTIONS` 요청으로 묻는 것
  - 요청 헤더: `Origin`, `Access-Control-Request-Method`, `Access-Control-Request-Headers`
  - 응답 헤더: `Access-Control-Allow-Origin`, `-Allow-Methods`, `-Allow-Headers`, `-Allow-Credentials`
  - 허용하지 않으면 실제 요청을 보내지 않음
- 쿠키를 함께 보낼 때 (`credentials`)
  - 응답에 `Access-Control-Allow-Credentials: true`가 있어야 함
  - 이때 `Access-Control-Allow-Origin: *`(와일드카드)는 쓸 수 없음 → 서버가 요청 origin 값을 그대로 돌려줌 (Spring `allowedOriginPatterns("*")`가 하는 일)
- `Access-Control-Allow-Origin` 값이 2개 이상이면 브라우저가 응답을 거절함 → 게이트웨이와 하위 서비스가 둘 다 붙이면 문제

## 4. 이 프로젝트 적용 (Tradegene Application)

- 모든 경로, GET·POST, 모든 헤더, credentials 허용은 기존 MSA와 같음 (ADR-016)
- 게이트웨이 전역 웹 필터가 처리 → 사전 요청은 하위로 보내지 않고 게이트웨이가 바로 응답, 게이트웨이 자체 오류 응답에도 CORS 헤더
- 하위 서비스도 CORS 헤더를 붙이므로 `Access-Control-Allow-Origin`·`-Allow-Credentials`는 게이트웨이 값 하나만 남김
- 허용 origin은 기존 MSA와 다르게 설정에 적은 화면 주소만 (ADR-038). 목록에 없으면 실제 요청도 403 → 하위 서비스까지 가지 않음

## 5. 관련 코드 (Code Reference)

- 클래스: `commandservice/infrastructure/config/CorsConfig.java` (`CorsWebFilter` 빈)
- 메서드: `CorsConfig.corsWebFilter()` — GET·POST, 모든 헤더, credentials는 starter `WebMvcAutoConfiguration` 35~41행과 같은 값. 허용 주소는 `gateway.cors.allowed-origins`에서 읽고 모양이 틀리면 기동 실패 (ADR-038)
- 설정: `application*.properties`
  - `spring.cloud.gateway.server.webflux.default-filters[0]=DedupeResponseHeader=Access-Control-Allow-Origin Access-Control-Allow-Credentials, RETAIN_FIRST`
- 테스트: `CorsTest`
  - `사전_요청_허용` (GET 사전 요청 200, 허용 헤더 응답)
  - `사전_요청_거절` (DELETE 사전 요청 403)
  - `하위_CORS_헤더_중복_없음` (하위가 다른 값을 보내도 게이트웨이 값 1개씩)
  - `게이트웨이_오류_CORS` (403·500·405 오류 응답에도 CORS 헤더)
  - `없는_경로_CORS` (404 오류 응답에도 CORS 헤더)
- 테스트 주의: 모의 요청 클라이언트(`@AutoConfigureWebTestClient`)는 URI에 scheme·host가 없어 CORS 처리기가 origin 형식 오류로 403을 냄 → CORS 테스트는 실제 포트로 요청 (확인됨(실행))

## 6. 대안과 비교 (Alternatives and Trade-offs)

| 방법 | 장점 | 단점 |
|---|---|---|
| 전역 `CorsWebFilter` (선택) | 모든 응답에 적용, 게이트웨이 오류도 화면이 읽음 | 하위 헤더 중복 제거 설정이 따로 필요 |
| Spring Cloud Gateway `globalcors` | 설정만으로 끝남 | 라우트가 매칭될 때만 적용 (가정, 문서 기준) |
| 하위 서비스에 맡김 | 중복 없음 | 사전 요청·게이트웨이 오류에 CORS가 없어 화면이 막힘 |
| 앞단(Envoy·Kong)에서 처리 | 게이트웨이 코드 없음 | 고객사마다 앞단이 달라 기대지 않음 (CLAUDE.md 1절) |

## 7. 실패 시나리오 (Failure Scenarios)

- 하위 서비스와 게이트웨이가 둘 다 `Access-Control-Allow-Origin`을 붙임 → 값 2개 → 브라우저가 응답 거절 (화면 콘솔에 CORS 오류). 중복 제거 필터로 막음. 확인됨(실행): 필터 없이 돌리면 두 헤더가 각 2개
- 허용하지 않은 메서드(DELETE 등)로 사전 요청 → 403 → 브라우저가 실제 요청을 안 보냄. 화면이 DELETE를 쓰게 되면 허용 메서드를 늘려야 함
- 모든 origin + credentials 허용 → 다른 사이트가 사용자 쿠키를 실어 호출하고 응답을 읽을 수 있음 → 허용 목록으로 막음 (ADR-038)
- 허용 목록에 화면 주소가 빠짐 → 그 화면의 요청이 모두 403. 프로토콜과 포트까지 같아야 함

## 8. 면접 설명 (Interview Explanation)

- "브라우저는 다른 출처의 응답을 기본으로 막고, 서버가 `Access-Control-Allow-*` 헤더로 허용 범위를 밝혀야 풀립니다. 사용자 정의 헤더를 쓰면 브라우저가 OPTIONS 사전 요청으로 먼저 묻습니다. 게이트웨이에서는 CORS를 전역 웹 필터 한 곳에서 처리해 게이트웨이가 직접 만드는 오류 응답에도 헤더가 붙게 했습니다. 하위 서비스도 같은 헤더를 붙이면 값이 2개가 되어 브라우저가 거절하므로, 라우팅 뒤 중복 제거 필터로 게이트웨이 값 하나만 남겼고 테스트로 중복이 실제로 생기는 것과 제거되는 것을 확인했습니다."

## 9. 관련 용어 (Related Terms)

- Preflight (사전 요청), Same-Origin Policy, CSRF, SameSite 쿠키 속성, `ErrorWebExceptionHandler`
