# ADR-038 허용한 화면 주소(Origin)에서 온 요청만 받음

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-24 |
| 결정자 | 사용자 (P3-7 계획 승인) |
| 관련 | P3-7, L-2, ADR-016 (CORS 처리 위치), ADR-035, open-questions Q16 |

## 1. 배경 (Context)

- 브라우저는 다른 웹 페이지가 시킨 요청에도 쿠키를 붙일 수 있음. 웹 세션 쿠키로 신원을 확인하면(ADR-035) 어느 화면에서 온 요청인지도 봐야 함
- 지금까지는 기존 MSA와 같게 모든 화면 주소를 허용함 (starter `WebMvcAutoConfiguration.java` 35~41행의 `allowedOriginPatterns("*")`)
- 브라우저는 화면 주소를 `Origin` 헤더에 적어 보냄. SDK처럼 브라우저가 아닌 프로그램은 보내지 않음

## 2. 결정 요인 (Decision Drivers)

- 보안: 우리 화면이 아닌 곳에서 온 요청을 입구에서 거절함
- 기존 시스템 호환성: 화면 코드를 바꾸지 않음. SDK에 영향이 없음
- 운영 복잡성: HTTP와 웹소켓에 같은 규칙을 씀

## 3. 대안 (Alternatives)

### A. 허용한 화면 주소만 받음 (선택)

- 장점: 설정 한 줄로 HTTP와 웹소켓을 함께 막음. 화면 코드를 바꾸지 않음
- 단점: 화면 주소가 바뀌면 설정도 바꾸고 다시 배포해야 함

### B. 모든 주소를 계속 허용

- 장점: 할 일이 없음
- 단점: 다른 페이지가 보낸 요청을 구분하지 못함

### C. CSRF 토큰

- 장점: 요청마다 확인함
- 단점: 화면의 모든 요청을 바꿔야 함. 웹소켓은 따로 처리해야 함

## 4. 결정 (Decision)

1. 허용할 화면 주소를 `gateway.cors.allowed-origins`에 적음 (쉼표 목록. 프로토콜, 호스트, 포트까지 정확히 일치)
2. 목록에 없는 Origin은 사전 요청, 실제 요청(GET 포함), 웹소켓 연결 모두 403. 하위 서비스를 부르지 않음 (`CorsWebFilter`)
3. 세션 쿠키로 온 요청이 GET, HEAD가 아니거나 웹소켓이면 Origin이 있어야 함. 없으면 403 `1002` (`JwtAuthenticationFilter`)
   - Origin을 세션 해독보다 먼저 봄 → 만료되거나 변조된 세션이어도 Origin이 없으면 401이 아니라 403. 이름이나 조각이 틀린 쿠키는 그 전에 401. 모두 거절이고 하위 서비스를 부르지 않음
4. Bearer로 온 요청은 Origin이 없어도 받음. SDK는 지금과 같음
5. 설정이 없거나 주소 모양이 아니면(`*` 포함) 기동하지 않음. 비워 두면 허용할 화면이 없다는 뜻. 공통 설정(`application.properties`)에는 두지 않고 환경별 설정마다 적음 → 빠졌을 때 다른 환경의 값이 쓰이지 않음
6. GET, POST, 모든 헤더, credentials 허용은 그대로. 화면 코드가 응답의 `trace_id`를 읽을 수 있게 `Access-Control-Expose-Headers`를 붙임

| 환경 | 값 |
|---|---|
| 로컬 | `http://localhost:3000` (`next dev` 기본 포트). `application-local.properties`에 적음 |
| 개발 서버 | 데스크톱 화면 주소 1개 |
| 테스트, 운영 | 비워 둠. 주소가 정해지면 채움 (L-2) |

- 게이트웨이 자신의 주소와 같은 Origin은 목록에 없어도 통과함 (Spring은 같은 출처로 보고 CORS 검사를 하지 않음). 운영에서 화면 주소의 `/app/api-gateway`로 연결하면 이 경우가 됨. 앞단이 HTTPS를 풀어 HTTP로 넘기면 프로토콜이 달라지므로 화면 주소를 목록에 적어야 함

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 다른 페이지가 시킨 요청이 하위 서비스까지 가지 않음
- 웹소켓 서비스가 모든 Origin을 받는 문제를 게이트웨이에서 막음

### 감수할 것 (Negative)

- 목록이 틀리면 그 화면의 요청이 모두 403이 됨
- 기존 MSA의 CORS 정책과 달라짐

### 남은 위험 (Risks)

- 쿠키는 `SameSite=Lax`라, 다른 페이지에서 링크를 눌러 여는 GET에는 쿠키가 붙고 Origin이 없음 → GET으로 데이터를 바꾸는 API가 있으면 막지 못함. 하위 서비스의 GET 전체는 확인하지 않음
- 기존 화면 주소로 바로 부르는 경로는 이 규칙이 걸리지 않음

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR38-001 | 허용한 주소의 사전 요청과 실제 요청 | 200, Allow-Origin은 게이트웨이 값 1개, `trace_id` 노출 | 확인됨(실행) (`CorsTest`) |
| ADR38-002 | 허용하지 않은 주소 5가지 (다른 호스트, 비슷한 이름, 다른 프로토콜, 다른 포트, `null`)의 사전 요청, GET, POST | 403, 하위 호출 0건 | 확인됨(실행) (`CorsTest`) |
| ADR38-003 | 세션 쿠키로 온 POST에 Origin이 없거나 비어 있음 | 403, 하위 호출 0건 | 확인됨(실행) (`SessionCookieAuthenticationTest`) |
| ADR38-004 | 웹소켓: 허용하지 않은 Origin, Origin 없음 | 101 전에 403 | 확인됨(실행) (`WebSocketRouteTest`) |
| ADR38-005 | Bearer로 온 POST와 웹소켓에 Origin이 없음 | 통과 | 확인됨(실행) (같은 테스트) |
| ADR38-006 | 설정이 없음, `*`, 주소가 아닌 값 | 기동 실패 | 확인됨(실행) (`CorsConfigTest`) |
| ADR38-007 | 개발 서버 화면의 실제 Origin | 통과 | 미확인 (공용 화면을 연결할 때) |

## 7. 다시 검토할 조건

- 운영 화면 주소와 HTTPS가 정해질 때 (L-2)
- GET으로 데이터를 바꾸는 API가 발견될 때
- 관리 화면(`/admin`)을 만들 때 (ADR-010)

## 8. 참고 (References)

- 코드: `CorsConfig`, `JwtAuthenticationFilter`
- [Spring WebFlux CORS](https://docs.spring.io/spring-framework/reference/web/webflux-cors.html)
