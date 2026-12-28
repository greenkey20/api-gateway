# 용어집 (Glossary)

- 용어 1개 = 1행. 정의는 짧게, 깊은 내용은 `docs/learning/<주제>.md` (3절 템플릿)
- 관리 규칙 = 모듈 `CLAUDE.md` 9절 (언제 더하고 언제 채우는지)
- "이 프로젝트에서의 의미"는 게이트웨이 코드·설계 기준으로만 씀 (회사 소스 경로·고객사 설정·구체적 보안 약점은 쓰지 않음)
- 학습 우선: P0 → P1 → P2 (2절). 학습 문서 칸이 "—"이면 아직 없음 (그 개념이 작업에 처음 쓰일 때 만듦)

## 1. 용어

### 게이트웨이·인증

| 용어 | 정의 | 이 프로젝트에서의 의미 | 우선 | 학습 문서 | 출처 |
|---|---|---|---|---|---|
| API Gateway | 클라이언트 요청이 들어오는 공통 입구. 인증·라우팅·정책을 한곳에서 처리 | 기존 서비스 코드를 바꾸지 않고 앞에 세우는 모듈 | P0 | `docs/learning/api-gateway.md` | microservices.io "API Gateway" 패턴, Microsoft .NET 마이크로서비스 가이드 |
| Reverse Proxy | 클라이언트를 대신해 뒤쪽 서버로 요청을 전달하고 응답을 돌려주는 서버 | 게이트웨이의 기본 통신 구조. 하위 서비스 응답 본문은 바꾸지 않고 전달 | P0 | — | — |
| Spring Cloud Gateway | 경로(route)·조건(predicate)·필터로 요청을 검사·전달하는 스프링 게이트웨이 라이브러리. Server WebFlux와 Server MVC가 있음 | Server WebFlux 사용 (ADR-001) | P0 | — | Spring Cloud Gateway 공식 문서 |
| JWT | 서명된 JSON 클레임 묶음 (헤더·본문·서명). 서버는 서명·만료로 위조 여부를 확인 | 발급처 2곳의 토큰을 게이트웨이가 검증 (알고리즘·클레임 구조가 다름). common 검증 구현 (P3-1) | P0 | `docs/learning/jwt.md` | RFC 7519 |
| 로그인 아이디 (`employeeNumber`, `employee_number`) | 사용자가 로그인 화면에 넣는 아이디. `users.user_defined_field` 값. 고객사에 따라 사번, 행번이라고 부름 | 신원 헤더 `employee_number`와 등록자, 수정자에 들어가는 값. 사용자 ID(`userId`, `users.id`, 숫자)와 다름 | P0 | `docs/learning/r2dbc.md` | 기존 common 소스 (확인됨(소스)) |
| 클레임 (Claim) | JWT 본문의 이름-값 항목 (`sub`·`exp`·`iss` 등) | common `sub`(로그인 아이디)·`userId`로 신원 헤더를 채움, `exp` 필수·`iss` 있으면 거절 (P3-1) | P0 | `docs/learning/jwt.md` | RFC 7519 4절 |
| Bearer 토큰 | 가진 사람이 곧 권한자로 취급되는 토큰. `Authorization: Bearer <토큰>`으로 보냄 | 쿠키보다 먼저 봄, 형식이 틀리면 쿠키로 내려가지 않고 거절 (ADR-011) | P0 | `docs/learning/jwt.md` | RFC 6750 |
| HMAC (HS256·HS512) | 같은 비밀 키로 서명하고 검증하는 방식. 숫자는 해시 길이(비트), HS512 키는 64바이트 이상 | common = HS512, auth = HS256. 키가 64바이트 미만이면 기동 실패 (ADR-029) | P0 | `docs/learning/jwt.md` | RFC 7518 3.2 |
| 알고리즘 고정 (alg pinning) | 토큰 헤더의 `alg`를 믿지 않고 서버가 허용할 알고리즘 하나만 정하는 것. 안 하면 `alg none`·다른 알고리즘으로 바꾼 토큰을 받아 주는 알고리즘 혼동(alg confusion)이 생길 수 있음 | common은 HS512만, auth는 HS256만 허용 → 같은 키로 다른 알고리즘 서명한 토큰을 서로 거절 (ADR-027, P3-2) | P0 | `docs/learning/jwt.md` | RFC 8725 3.1 |
| `JwtParser` | JJWT 라이브러리의 토큰 읽기 객체. 문자열 해석(파싱)·서명 확인·만료 확인을 설정대로 한 번에 함 | 발급처마다 빈 1개 (`commonJwtParser`·`authJwtParser`, `JwtConfig`). 기존 문서의 "검증기(`JwtParser`)"와 같은 것 | P1 | `docs/learning/jwt.md` | JJWT `JwtParser` API 문서 |
| 발급처 판별 (issuer routing) | 토큰을 어느 발급처 규칙으로 확인할지 고르는 단계 | 쿠키는 이름으로, Bearer는 서명 확인 전 헤더 `alg`로 경로만 고름. 고른 `JwtParser`가 알고리즘·`iss`를 다시 강제 (ADR-030) | P1 | `docs/learning/jwt.md` | RFC 7515 4.1.1 |
| 시각 오차 허용 (Clock Skew) | 서버 간 시계 차이를 만료 판정에서 얼마나 봐줄지 정하는 값 | 0 (만료 시각이 지나면 바로 거절) | P1 | `docs/learning/jwt.md` | RFC 7519 4.1.4 |
| 압축 폭탄 (Zip Bomb) | 작게 압축된 값이 풀리면서 메모리·CPU를 크게 쓰게 하는 공격 | 헤더 `zip`이 있는 토큰은 서명 검증 전에 거절 (P3-1) | P1 | `docs/learning/jwt.md` | RFC 8725 3.6 |
| Authentication (인증) | 요청한 사람이 누구인지 확인하는 것 | JWT 서명·만료·발급처 검증 | P0 | — | — |
| Authorization (인가) | 확인된 사용자가 무엇을 할 수 있는지 판단하는 것 | API별 허용 역할 검사 (업무 데이터 소유 확인은 서비스 책임) | P0 | — | — |
| Sanitize | 외부에서 들어온 신뢰할 수 없는 값을 지우고 검증한 값으로 다시 채우는 것 | 신원 헤더 2개와 `trace_id`를 항상 덮어씀 | P0 | — | 토스 SLASH23 사례 |
| Fail closed | 확인할 수 없으면 허용하지 않고 거절하는 원칙 | 토큰 검증·사용자 조회 실패·시간 초과 → 거절, 대체값 없음. 관리 API 인가(ADR-010)·쿠키 둘 공존(ADR-011)도 이 원칙 | P0 | — | — |
| Fail open | 확인할 수 없으면 허용하는 원칙 (fail closed의 반대) | 신원 확인이 아닌 보호 장치에만: 사용량 제한 Redis 장애 시 통과 (ADR-013, 1/8까지) | P1 | — | — |
| CSRF (Cross-Site Request Forgery) | 다른 사이트가 사용자 브라우저에 저장된 쿠키를 실어 요청을 보내게 하는 공격 | 화면 쿠키로 온 요청은 허용한 화면 주소에서 온 것만 받음 (ADR-038). 관리 API 자격 증명을 정할 때도 고려 (ADR-010) | P1 | — | OWASP CSRF |
| CORS (Cross-Origin Resource Sharing) | 브라우저가 다른 출처(scheme·host·port)의 서버 응답을 읽어도 되는지 서버가 응답 헤더(`Access-Control-Allow-*`)로 알려 주는 규칙 | 게이트웨이 전역 웹 필터로 적용, 하위 CORS 헤더는 게이트웨이 값 하나만 남김 (ADR-016). 설정에 적은 화면 주소만 허용 (ADR-038) | P1 | `docs/learning/cors.md` | MDN "Cross-Origin Resource Sharing (CORS)" |
| Origin 헤더 | 브라우저가 요청을 시킨 화면의 주소(프로토콜, 호스트, 포트)를 적어 보내는 헤더. 화면 코드가 바꿀 수 없음 | 허용한 화면에서 온 요청인지 확인함 (ADR-038) | P1 | `docs/learning/cors.md` | RFC 6454 |
| 웹소켓 (WebSocket) | HTTP로 연결을 시작한 뒤 끊지 않고 양쪽이 메시지를 주고받는 방식 | 화면의 실시간 시세 연결. 인증은 연결을 맺을 때 한 번 (`guide/architecture.md` 3-6절) | P1 | — | RFC 6455 |
| Preflight (사전 요청) | 실제 요청 전에 브라우저가 `OPTIONS` 메서드로 허용 메서드·헤더를 묻는 요청 | 게이트웨이가 하위로 보내지 않고 바로 응답. 허용 안 된 메서드(예 DELETE)는 403 | P1 | `docs/learning/cors.md` | MDN "Preflight request" |
| SameSite 쿠키 속성 | 다른 사이트에서 시작된 요청에 쿠키를 실을지 정하는 속성 (Strict·Lax·None) | 게이트웨이 관리 쿠키 = Strict (ADR-010) | P1 | — | MDN Set-Cookie |
| Host-only Cookie | Domain 속성 없이 설정해 발급한 호스트에만 보내지는 쿠키 | 발급처가 다른 쿠키 두 개가 같은 경로에 함께 실릴 수 있는 이유 → 출처 우선순위 결정 (ADR-011) | P2 | — | RFC 6265 |
| RBAC | 역할(role)에 권한을 주고 사용자는 역할로 권한을 받는 방식 | API 권한을 기존 역할로 지정 | P1 | — | — |
| ABAC | 사용자·대상·환경 속성 조합으로 권한을 정하는 방식 | 쓰지 않음 (비교 대상) | P2 | — | — |
| JWE (JSON Web Encryption) | 내용까지 암호화한 토큰. 키가 있어야 읽을 수 있음. 서명만 한 것은 JWS | 웹 세션 쿠키가 JWE. common, auth, 게이트웨이 토큰은 JWS | P1 | `docs/learning/jwt.md` | RFC 7516 |
| HKDF (HMAC-based Key Derivation Function) | 비밀 값 하나에서 정한 길이의 암호 키를 만드는 계산 | 웹의 `NEXTAUTH_SECRET`에서 세션 쿠키를 푸는 32바이트 키를 만듦 (ADR-035) | P2 | — | RFC 5869 |
| `jti` (JWT ID) | 토큰마다 다른 고유 번호 | 게이트웨이 토큰에 넣음. 토큰을 하나씩 취소하는 기능을 만들 때 씀 (L-2) | P2 | `docs/learning/jwt.md` | RFC 7519 4.1.7 |
| 게이트웨이 토큰 | 게이트웨이가 발행하는 JWT | Python SDK가 로그인하면 받는 10시간 토큰, HS384 (ADR-033) | P0 | `docs/learning/jwt.md` | — |
| NextAuth | Next.js용 로그인 라이브러리. 로그인에 성공하면 암호화한 세션 쿠키를 만듦 | `tradegene-desktop/web`이 씀. 세션 쿠키로 화면 사용자를 확인함 (ADR-035) | P1 | — | next-auth 4.24.14 |
| API 키 | 프로그램마다 나눠 주는 긴 비밀 문자열 | 쓰지 않음. 만들 조건은 ADR-037 | P2 | — | — |
| mTLS | 서버와 클라이언트가 서로 인증서를 확인하는 방식 | 쓰지 않음. 고객사가 요구할 때만 검토 (ADR-037) | P2 | — | RFC 8705 |
| OAuth2·OIDC | OAuth2 = 권한 위임 표준, OIDC = 그 위의 신원 확인 계층 | 쓰지 않음. SSO·외부 연동 검토 때 비교 대상 | P2 | — | — |

### 리액티브·실행 방식

| 용어 | 정의 | 이 프로젝트에서의 의미 | 우선 | 학습 문서 | 출처 |
|---|---|---|---|---|---|
| WebFlux | 스프링의 논블로킹 웹 프레임워크 (Reactor 기반) | 게이트웨이 실행 방식 (ADR-001) | P0 | `docs/learning/webflux.md` | Spring Framework 문서 |
| Reactor (Mono·Flux) | 리액티브 스트림 구현. Mono = 0~1개, Flux = 0~N개 결과를 나중에 받는 타입 | 모든 요청 처리·하위 호출·Redis 호출의 반환형 | P0 | `docs/learning/webflux.md` | Project Reactor 문서 |
| Netty | 이벤트 기반 비동기 네트워크 프레임워크 | WebFlux 게이트웨이의 서버 (Tomcat 대신) | P0 | — | — |
| Event Loop (이벤트 루프) | 적은 수의 스레드가 여러 요청의 입출력 이벤트를 번갈아 처리하는 구조 | 스레드 수가 CPU 코어 수 수준 → 한 곳의 블로킹이 전체 지연으로 번짐 | P0 | — | — |
| Blocking (블로킹) | 결과가 올 때까지 스레드가 멈춰 기다리는 호출 | 요청 경로에서 금지 (JDBC·`block()`·동기 I/O) | P0 | — | — |
| BlockHound | 논블로킹 스레드에서 블로킹 호출이 일어나면 검출하는 도구 | 테스트에 설치 → 검출 시 테스트 실패, 블로킹 재현 검증 (P2-3, 예외는 리눅스의 난수 읽기 1개, ADR-002) | P0 | `docs/learning/blockhound.md` | reactor/BlockHound |
| `BlockingOperationError` | BlockHound가 논블로킹 스레드에서 블로킹 호출을 발견하면 던지는 오류 | `BlockHoundDetectionTest`가 이 오류로 검출을 확인 | P1 | `docs/learning/blockhound.md` | reactor/BlockHound |
| Backpressure | 받는 쪽이 처리할 수 있는 만큼만 요청해 생산·소비 속도를 맞추는 것 | Reactor 기본 동작. 게이트웨이에서 직접 다루는 곳은 아직 없음 | P1 | — | Reactive Streams 명세 |
| `ErrorWebExceptionHandler` (전역 예외 처리) | WebFlux에서 처리되지 않은 예외를 받아 응답을 만드는 전역 처리기. `@Order`가 작을수록 먼저 동작 (Spring Boot 기본 처리기는 -1) | `@Order(-2)` 처리기가 모든 예외를 공통 응답 형식(`ApiResponse`)으로 바꿈 (P2-2, ADR-017) | P1 | — | Spring Boot 문서 "Error Handling — WebFlux" |
| 공통 응답 형식 (`ApiResponse`) | 기존 MSA가 모든 응답을 감싸는 JSON 모양 `{"status":"success"\|"error","content":…}` | 게이트웨이가 직접 만드는 응답(거절·관리 API)에만 씀. 하위 서비스 응답은 감싸지 않음 (PAT-001) | P0 | — | 기존 starter 소스 (확인됨(소스)) |
| R2DBC | 관계형 DB용 논블로킹 접근 표준 (Reactive Relational Database Connectivity) | 게이트웨이 PostgreSQL 접근 방식 (ADR-002, 채택). 요청 경로는 DB를 읽지 않고 관리 API·정책 재적재에서만 씀 | P1 | `docs/learning/r2dbc.md` | R2DBC 명세 |
| Spring Data R2DBC (`DatabaseClient`) | R2DBC 위의 스프링 데이터 접근 계층. 연관 매핑·지연 로딩 없음 | `adapter/database`의 Reader·Store 구현 (ADR-002) | P1 | `docs/learning/r2dbc.md` | Spring Data R2DBC 문서 |
| Auditing (`@CreatedBy`, `ReactiveAuditorAware`) | 엔티티를 저장할 때 누가 언제 등록하고 고쳤는지 자동으로 적는 Spring Data 기능 | `BaseEntity`의 등록/수정 기록 칸 4개를 채움. 로그인 아이디가 없으면 저장을 거절 (`AuditConfig`, ADR-002) | P1 | `docs/learning/r2dbc.md` | Spring Data R2DBC 문서 "Auditing" |
| Reactive Transaction (`@Transactional`) | 스레드 대신 Reactor Context에 트랜잭션 문맥을 싣는 스프링 트랜잭션 방식 | 관리 API 쓰기 트랜잭션 경계 = application service (`ApiService`, ADR-002, PAT-014) | P1 | `docs/learning/r2dbc.md` | Spring Framework 문서 |
| `Schedulers.boundedElastic()` | 블로킹 작업을 이벤트 루프 밖에서 돌리기 위한, 상한이 있는 Reactor 스레드 풀 | 불가피한 블로킹의 격리 수단 (모듈 `CLAUDE.md` 7절). DB에는 쓰지 않기로 함 (ADR-002 대안 B) | P1 | — | Project Reactor 문서 |
| Connection Pool (HikariCP·r2dbc-pool) | DB 연결을 미리 만들어 두고 빌려 쓰는 저장소. 크기·대기 시간이 장애 동작을 정함 | r2dbc-pool `maxSize`·`maxAcquireTime`을 설정에 명시 (5개, 3초, `DatabaseConfig`) | P1 | `docs/learning/r2dbc.md` | 각 라이브러리 문서 |

### 트래픽 제어·장애 격리

| 용어 | 정의 | 이 프로젝트에서의 의미 | 우선 | 학습 문서 | 출처 |
|---|---|---|---|---|---|
| Rate Limiting (사용량 제한) | 일정 시간 동안 허용하는 요청 수를 제한하는 것 | API별 한도, 인스턴스 사이 카운터는 Redis로 공유 | P0 | — | — |
| Token Bucket | 일정 속도로 토큰을 채우고 요청마다 토큰을 써서 제한하는 알고리즘. 순간 몰림을 버킷 크기만큼 허용 | Redis 기반 사용량 제한의 알고리즘 후보 | P0 | — | — |
| Atomicity·Lua Script (Redis) | 여러 명령을 한 번에 실행해 중간에 다른 요청이 끼지 않게 하는 것. Redis는 Lua 스크립트를 원자적으로 실행 | 여러 인스턴스가 같은 카운터를 동시에 고칠 때 정확성 | P0 | — | Redis 문서 |
| Timeout | 정한 시간 안에 응답이 없으면 기다리기를 그만두는 것 | 모든 하위 호출·사용자 조회에 필수. 라우트는 전체 130초 (`RouteDeadlineFilter`, ADR-034) | P1 | — | — |
| 자동 재전송 (retry) | HTTP 클라이언트가 연결이 끊긴 요청을 스스로 한 번 더 보내는 것 | 라우트용과 common용 클라이언트에서 끔 (`disableRetry(true)`, ADR-032) | P1 | — | reactor-netty 문서 |
| Circuit Breaker (서킷 브레이커) | 하위 서비스 실패가 기준을 넘으면 잠시 호출을 멈추고 바로 실패 응답하는 장치 (CLOSED·OPEN·HALF_OPEN) | API별 장애 격리 정책 | P1 | — | Resilience4j 문서 |
| Bulkhead | 자원(스레드·연결)을 구역별로 나눠 한 구역의 고장이 다른 구역으로 번지지 않게 하는 것 | 비교 대상 (WebFlux는 스레드 풀 고갈 위험이 작음, ADR-001) | P1 | — | — |
| 관찰 모드 | 규칙을 적용하지 않고 세기·기록만 하는 단계 | 사용량 제한 기준값 근거 수집, 운영 단계 전환 | P1 | — | — |
| Request Coalescing (요청 묶기) | 같은 키의 동시 조회를 하나로 묶어 원천 호출을 1회로 줄이는 것 | 같은 사용자 동시 요청의 사용자 조회 1회 (P3-4에서 결정) | P1 | — | — |

### 정책 동기화·라우팅

| 용어 | 정의 | 이 프로젝트에서의 의미 | 우선 | 학습 문서 | 출처 |
|---|---|---|---|---|---|
| Dynamic Routing (동적 라우팅) | 재시작 없이 실행 중에 경로 목록을 바꾸는 것 | DB의 API 목록 → 라우트(`RouteCacheStoreImpl`), 미등록 경로 404. 원천은 `gateway.route.source`로 고름 (ADR-039) | P1 | — | — |
| Static Route (정적 라우트) | 설정 값으로 기동 때 정해지는 라우트 (동적 라우팅의 반대) | 개발 서버 설정(`application-dev.properties`)에 서비스 라우트를 둠 (ADR-032). 기본 설정에는 없고, 테스트는 `@DynamicPropertySource`로 넣음 (ADR-025) | P2 | — | Spring Cloud Gateway 문서 |
| Route·Predicate | 라우트 = "이 주소로 온 요청은 저 서비스로 보낸다"는 규칙 한 건, Predicate = 요청이 그 라우트에 맞는지 판정하는 조건 (예 `Path=`) | 예약 경로 판정은 `Path=` 술어와 같은 경로 값(`valueToMatch`)으로 함 (ADR-024). 서비스마다 라우트 1건 (ADR-032) | P1 | `docs/learning/api-gateway.md` | Spring Cloud Gateway 문서 |
| GlobalFilter | 라우트가 매칭된 모든 요청에 적용되는 Spring Cloud Gateway 필터 | `ReservedPathFilter` (가장 먼저 실행) | P1 | — | Spring Cloud Gateway 문서 |
| 예약 경로 (Reserved Path) | 게이트웨이 자신이 처리하고 하위로 넘기지 않는 경로 앞부분 | `/admin`·`/api`·`/metrics` (ADR-008), 전달 차단 = ADR-024 | P1 | — | — |
| 경로 매개변수 (matrix variable) | 경로 조각 뒤 `;` 다음에 붙는 값 (`/api;x=1`). 경로 매칭 때는 떼고 봄 | 예약 경로 판정 우회 수단이라 떼고 판정 (ADR-024) | P2 | — | RFC 3986 3.3, Spring `PathContainer` |
| 점 조각 (dot segment) | 경로의 `.`·`..` 조각. 서버가 정규화하면 앞 조각을 지움 | 게이트웨이는 정규화하지 않고 거절 (ADR-024) | P2 | — | RFC 3986 5.2.4 |
| Hop-by-hop 헤더 | 연결 구간마다만 의미가 있어 프록시가 전달하지 않는 헤더 (`Connection`·`Transfer-Encoding` 등) | 정적 라우트 테스트의 그대로 전달 비교에서 뺌. 하위로 보낼 `Connection`은 `Upgrade`만 남겨 신원 헤더가 지워지지 않게 함 (ADR-005) | P2 | — | RFC 9110 7.6.1 |
| Policy Cache (정책 캐시) | 매 요청마다 DB를 읽지 않도록 정책을 메모리에 두는 것 | 원천은 DB, 인스턴스마다 메모리 사본 | P1 | `docs/learning/policy-sync.md` | — |
| Redis Pub/Sub | Redis로 메시지를 구독자 전체에 방송하는 기능. 받지 못한 메시지는 다시 오지 않음 | 라우트가 바뀌었다는 신호 (`RouteProducerImpl`, `RouteConsumer`). 놓칠 때를 대비해 30초마다 다시 적재함 (ADR-040) | P1 | `docs/learning/policy-sync.md` | Redis 문서 |
| keepalive (TCP) | 오가는 것이 없는 연결에 가끔 신호를 보내 상대 호스트가 살아 있는지 보는 운영체제 기능. 프로그램이 답하는지는 보지 않음 | 게이트웨이의 DB 연결에 켬. 사라진 DB 호스트를 기다리는 접속이 끝나게 함. 호스트가 살아 있고 DB만 멎은 경우는 풀지 못함 (ADR-040) | P1 | `docs/learning/policy-sync.md` | Linux `tcp(7)` |
| 표 잠금 (`LOCK TABLE … SHARE ROW EXCLUSIVE`) | 트랜잭션이 끝날 때까지 다른 트랜잭션이 같은 표에 저장하지 못하게 막는 PostgreSQL 명령. 이 종류는 조회를 막지 않음 | 관리 API가 `tagw.apis`에 저장하기 전에 씀. 겹쳐 온 요청이 서로 맞지 않는 행을 함께 저장하는 것을 막음 | P1 | `docs/learning/r2dbc.md` | PostgreSQL 문서 "Explicit Locking" |
| Transaction Isolation (`READ COMMITTED`·`REPEATABLE READ`) | 동시에 실행되는 트랜잭션이 서로의 변경을 어디까지 보는지 정하는 수준. PostgreSQL 기본 `READ COMMITTED`는 문장마다, `REPEATABLE READ`는 트랜잭션 전체가 한 스냅샷을 봄 | 정책 재적재가 여러 표를 한 시점 기준으로 읽도록 `REPEATABLE READ` [제안] (ADR-002) | P1 | — | PostgreSQL 문서 "Transaction Isolation" |
| Last-known-good Snapshot | 재적재가 실패했을 때 유지하는 마지막 정상 정책 사본 | 다시 적재하지 못하면 이전 라우트 목록을 기한 없이 쓰고 지표로 알림 (ADR-040) | P1 | `docs/learning/policy-sync.md` | — |
| Keyset Pagination | 마지막으로 본 키보다 큰 행을 읽어 다음 페이지를 만드는 방식 (offset 미사용) | 관리 API `scroll` (`last_api_id`, `has_next`, `ApiQueryReaderImpl`, PAT-011) | P1 | — | — |
| Optimistic Locking | 버전 값 비교로 동시 수정 충돌을 감지하고 한쪽을 거절하는 방식 | 관리 API 동시 수정 규칙 후보였으나 쓰지 않기로 함 → 마지막 저장 우선 (ADR-002 U5, P1-2 결정 1B) | P1 | — | — |

### 관측성

| 용어 | 정의 | 이 프로젝트에서의 의미 | 우선 | 학습 문서 | 출처 |
|---|---|---|---|---|---|
| `trace_id` | 요청 하나를 여러 서비스 로그에서 이어 찾기 위한 번호 | 게이트웨이가 UUID 1개를 만들어 하위 요청·응답 헤더에 넣음 | P1 | `docs/learning/trace-access-log.md` | — |
| 접근 로그 (Access Log) | 요청마다 누가, 무엇을, 언제 불렀고 어떻게 끝났는지 남기는 기록 | 요청 1건 = 1줄, 표준 출력 → Loki (ADR-006, ADR-022) | P1 | `docs/learning/trace-access-log.md` | — |
| MDC (Mapped Diagnostic Context) | 로그 한 줄에 함께 찍을 값을 스레드에 묶어 두는 저장소 | 로그의 `[traceId]` 칸. 스레드가 바뀌는 WebFlux에서는 로그를 남기는 순간에만 넣고 바로 뺌 | P1 | `docs/learning/trace-access-log.md` | SLF4J `MDC` API 문서 |
| Reactor Context | 스레드가 아니라 비동기 처리 흐름에 값을 묶어 두는 저장소 | `trace_id`를 common 호출까지 넘김 (`contextWrite`, `deferContextual`) | P1 | `docs/learning/trace-access-log.md` | Reactor 참고 문서 "Context" |
| `beforeCommit` | 응답 상태와 헤더를 보내기 직전에 실행할 일을 등록하는 Spring WebFlux 메서드 | 응답 헤더 `trace_id`를 1개로 맞추고, 오류 응답의 상태가 정해진 뒤 접근 로그를 남김 | P2 | `docs/learning/trace-access-log.md` | Spring `ReactiveHttpOutputMessage` API 문서 |
| W3C Trace Context | 분산 추적 문맥을 HTTP 헤더(`traceparent`)로 전파하는 표준 | 쓰지 않음 (기존 시스템이 `trace_id` 헤더 사용). 비교 대상 | P1 | — | W3C Trace Context |
| Micrometer | JVM 애플리케이션 지표 수집 API | 라우트별 요청 수·지연 지표 (`api-gateway.requests`, `AccessLogFilter`) | P1 | — | — |
| 지연 구간 (Histogram Bucket) | 걸린 시간을 정해 둔 경계값으로 나눠 세는 칸. 95% 지연 같은 값을 여러 인스턴스를 합쳐 어림할 수 있음 | 0.1초부터 130초까지 7개 (`management.metrics.distribution.slo.*`) | P1 | — | Micrometer 문서 "Histograms and percentiles" |
| Prometheus | 지표를 주기적으로 긁어 가는(scrape) 시계열 DB | 파드 어노테이션으로 수집 대상 등록 | P1 | — | — |
| Loki·Grafana | Loki = 로그 저장소, Grafana = 로그·지표 조회·대시보드 | 접근 로그 조회, `trace_id` 검색, 대시보드 | P1 | — | — |
| Spring Boot Actuator | 헬스·지표 등 운영용 엔드포인트를 제공하는 Boot 모듈. 노출 목록(`management.endpoints.web.exposure.include`)으로 웹 공개 범위를 정함 | 기준 경로 `/metrics`, 노출은 `health`·`prometheus`만 (P2-1). 그 밖의 경로(`restart`·`env` 등)는 404 | P1 | — | Spring Boot 문서 "Actuator" |
| Health Group | Actuator 헬스 지표 가운데 일부만 묶어 별도 경로로 내보내는 설정. readiness·liveness 그룹이 대표적 | `/metrics/health/readiness`·`liveness`. readiness에 라우트 첫 적재 여부(`routeLoad`)를 넣음 (ADR-002 U4, ADR-039) | P1 | — | Spring Boot 문서 "Kubernetes Probes" |

### 배포·화면

| 용어 | 정의 | 이 프로젝트에서의 의미 | 우선 | 학습 문서 | 출처 |
|---|---|---|---|---|---|
| Kubernetes Gateway API·HTTPRoute | 쿠버네티스 트래픽 진입 표준. HTTPRoute = 경로별로 어느 서비스로 보낼지 정하는 설정 | `/app/api-gateway` 경로 등록 (작성은 인프라) | P2 | — | Gateway API 공식 문서 |
| URLRewrite·X-Forwarded-Prefix | 앞단이 경로 앞부분을 떼고 전달하면서 뗀 경로를 헤더로 알려 주는 방식 | 내장 관리 화면 링크 경로 유지 | P2 | — | — |
| Helm | 쿠버네티스 배포 설정을 템플릿·값 파일로 관리하는 도구 | 게이트웨이 템플릿·값 추가는 인프라에 요청 | P2 | — | — |
| Harbor | 컨테이너 이미지·Helm 차트(OCI)를 보관하는 사설 레지스트리 | 빌드된 배포 차트를 보관하는 곳 (인프라 소관) | P2 | — | Harbor 공식 문서 |
| Pod Anti-Affinity | 조건에 맞는 다른 파드가 있는 노드에는 새 파드를 두지 않도록 하는 배치 규칙. `required…`면 지킬 수 없을 때 파드가 뜨지 않음 | 기존 배포 템플릿이 같은 앱 파드를 노드마다 1개로 제한 → 게이트웨이 복제 수는 노드 수 이하 | P2 | — | Kubernetes 문서 "Assigning Pods to Nodes" |
| Kubernetes Secret | 비밀번호·키 같은 작은 비밀 값을 파드 밖에 두고 환경 변수·파일로 넣어 주는 쿠버네티스 객체 | 기존 템플릿은 DB 접속에만 선택적으로 씀. 서명 키에는 쓰지 않음 (ADR-029: 기존처럼 설정 파일) | P2 | — | Kubernetes 문서 "Secrets" |
| ArgoCD | Git·레지스트리에 있는 원하는 상태를 쿠버네티스에 맞춰 적용하는 GitOps 배포 도구 | 개발 서버 차트 설치를 맡는 도구로 추정 (가정). 차트 설치는 인프라 소관 | P2 | — | Argo CD 공식 문서 |
| Readiness Probe | 파드가 요청을 받을 준비가 됐는지 쿠버네티스가 확인하는 검사 | `/metrics/health/readiness`. 라우트를 DB에서 가져오면 첫 적재 전까지 DOWN (ADR-002 U4) | P1 | — | Kubernetes 문서 |
| Liveness Probe | 컨테이너가 살아 있는지 쿠버네티스가 확인하는 검사. 실패가 이어지면 컨테이너를 재시작 | `/metrics/health/liveness`. DB·정책 상태는 넣지 않음 [제안] (재시작 반복 방지) | P1 | — | Kubernetes 문서 "Liveness, Readiness, and Startup Probes" |
| Startup Probe | 컨테이너 기동이 끝날 때까지 다른 검사를 미루고, 정한 횟수 안에 성공하지 못하면 재시작시키는 검사 | 기존 배포 템플릿은 readiness 경로를 씀 (확인됨(소스)). 게이트웨이 설정은 인프라 소관이라 모름 → U4와 관련 | P1 | — | Kubernetes 문서 "Liveness, Readiness, and Startup Probes" |
| Testcontainers | 테스트 중 Docker로 실제 DB 등을 띄우는 라이브러리 | 개발 DB와 같은 버전의 PostgreSQL을 띄워 저장소를 테스트함 (`support/PostgresTestContainer`). Docker가 있는 WSL에서만 돎 (ADR-002 U7) | P2 | `docs/learning/r2dbc.md` | Testcontainers 문서 |
| Thymeleaf | 서버가 HTML을 만들어 보내는 템플릿 엔진 | 1/8까지 내장 관리 화면 | P2 | — | — |

### 빌드·테스트

| 용어 | 정의 | 이 프로젝트에서의 의미 | 우선 | 학습 문서 | 출처 |
|---|---|---|---|---|---|
| ArchUnit | 패키지·클래스 의존 규칙을 단위 테스트로 검사하는 Java 라이브러리 | 패키지 뼈대·의존 방향을 테스트로 강제 (ADR-015, SKEL-010) | P1 | `docs/learning/archunit.md` | ArchUnit 사용자 안내서 |
| 스크래치패드 (scratchpad) | AI 도구가 작업 중에 쓰는 임시 폴더. 저장소 밖에 있고 세션마다 다름 | 테스트 출력, 비교용 스크립트, 검토 요청문을 잠시 둠. 지워질 수 있어 남길 것은 `docs/`로 옮김 | P2 | — | Claude Code 문서 |
| Gradle Toolchain | Gradle을 실행하는 JDK와 별개로 컴파일·테스트에 쓸 JDK 버전을 고정하는 기능 | Java 17 고정. 로컬 WSL에 JDK 17을 설치해 자동 감지로 씀 (P2-1) | P2 | — | Gradle 문서 "Toolchains for JVM projects" |
| Lombok | 애노테이션을 보고 컴파일 때 getter·생성자·logger 코드를 만들어 주는 라이브러리 | 기존 MSA와 같게 DTO `@Data`, 주입 `@RequiredArgsConstructor`, logger `@Slf4j` (PAT-030, ADR-018) | P1 | — | Project Lombok 문서 |
| 애노테이션 처리기 (annotation processor) | 컴파일 중에 애노테이션을 읽어 코드를 만들거나 검사하는 javac 확장 | lombok이 이 방식으로 동작 → `build.gradle`에 `annotationProcessor` 선언 | P2 | — | Java `javax.annotation.processing` API 문서 |
| 애노테이션 보존 정책 (Retention) | 애노테이션이 소스·클래스 파일·실행 시점 중 어디까지 남는지 (`SOURCE`·`CLASS`·`RUNTIME`) | lombok 애노테이션은 `SOURCE`라 ArchUnit이 못 봄 → reviewer가 확인 (ADR-018) | P2 | — | Java `java.lang.annotation.RetentionPolicy` 문서 |
| Java record | 칸·생성자·접근자·`equals`를 한 줄로 선언하는 불변 데이터 클래스 (Java 16+) | 쓰지 않음 (ADR-018) | P2 | — | JEP 395 |
| 생성자 주입 / 필드 주입 | 의존 객체를 생성자 인자로 받는 방식 / 필드에 `@Autowired`·`@Value`로 바로 넣는 방식 | 생성자 주입 (`private final`, `@RequiredArgsConstructor`). 설정 값만 `@Value` 필드로 받고, 그 밖의 필드 주입은 ArchUnit으로 금지 (ADR-018) | P1 | — | Spring Framework 문서 "Dependency Injection" |
| ArchCondition | ArchUnit 기본 문법으로 못 쓰는 검사를 직접 정의하는 조건 객체 | `ErrorInfo` enum 모양·`@JsonNaming` 검사 (ADR-018) | P2 | `docs/learning/archunit.md` | ArchUnit 사용자 안내서 |
| 목 서버 (Mock Server) | 테스트에서 실제 하위 서비스 대신 정해 둔 응답을 돌려주는 가짜 서버 | `support/MockDownstreamServer` (reactor-netty, `127.0.0.1`·임의 포트, ADR-025) | P1 | — | — |
| Loopback 주소 | 자기 컴퓨터를 가리키는 주소 (`127.0.0.1`·`::1`·`localhost`) | 테스트 외부 연결 차단기는 IP 문자열 `127.0.0.1`·`::1`만 허용하고 그 밖 연결을 막음 (`localhost` 이름은 허용 안 함, ADR-025) | P2 | — | RFC 6890 |
| 외부 연결 차단기 (테스트 전용, outbound connection guard) | 테스트 중 게이트웨이가 하위로 여는 연결을 검사해 자기 컴퓨터(loopback) 밖이면 연결 전에 막는 테스트 장치 | `support/LoopbackOnlyHttpClientConfiguration`의 `LoopbackOnlyGuard`. 테스트가 실수로 회사 서버·인터넷에 요청을 보내지 않게 함 (SKEL-009, ADR-025). 운영 코드에는 없음. 업계 표준 용어는 아니고 이 프로젝트 이름 (코드 이름 `Guard` = 지키는 것, 일반 개념은 테스트 네트워크 격리·외부(egress) 연결 차단) | P2 | — | — |
| `HttpClientCustomizer` | Spring Cloud Gateway가 하위 전달용 Reactor Netty `HttpClient`를 만들 때 설정을 더하는 확장점 | 테스트 외부 연결 차단기를 붙이는 곳 (ADR-025) | P2 | — | Spring Cloud Gateway 소스 |

## 2. 학습 우선순위

| 우선 | 주제 | 쓰일 작업 (노션 작업 일지 2.1 WBS) |
|---|---|---|
| P0 | API Gateway, Reverse Proxy, JWT(클레임·Bearer·HMAC·알고리즘 고정), Authentication/Authorization | P2 골격, P3 인증 |
| P0 | WebFlux, Reactor, Netty, Event Loop, Blocking | P1-1 ADR-002, P2 골격 |
| P0 | Redis Token Bucket, Atomicity, Lua Script | P4-7 사용량 제한 |
| P1 | Circuit Breaker, Timeout, Bulkhead | P3-3 사용자 조회 타임아웃, P4-8 |
| P1 | Dynamic Routing, Policy Cache, Redis Pub/Sub | P4-4, P4-6 |
| P1 | Trace Context, Micrometer, Prometheus | P3-5, P5-1 |
| P2 | OAuth2, OIDC, SSO, SAML | 1/8 이후 외부 연동 검토 |
| P2 | Kubernetes Gateway API, HTTPRoute, Helm, Pod Anti-Affinity, Kubernetes Secret | P2-4 인프라 요청 |

- 학습 문서는 실제 설계 판단에 필요한 개념만. 한 주제 안의 세부 개념(예: Circuit Breaker의 CLOSED·OPEN·HALF_OPEN·실패율·느린 호출 비율·슬라이딩 윈도·대기 시간·Fallback)은 그 학습 문서 3절에 둠

## 3. 학습 문서 템플릿 (`docs/learning/<주제>.md`)

```markdown
# <용어>

## 1. 정의 (Definition)
## 2. 왜 생겼나 (Why It Exists)
## 3. 작동 원리 (How It Works)
## 4. 이 프로젝트 적용 (Tradegene Application)
## 5. 관련 코드 (Code Reference)
- 클래스:
- 메서드:
- 설정:
- 테스트:
## 6. 대안과 비교 (Alternatives and Trade-offs)
## 7. 실패 시나리오 (Failure Scenarios) — 어떻게 실패하고 어떻게 복구하나
## 8. 면접 설명 (Interview Explanation) — 3년 차 서버 개발자 수준 요약
## 9. 관련 용어 (Related Terms)
```

- 5·7절은 구현한 작업에서 채움 (구현 전에는 "구현 전"이라고 둠)
- 출처는 공식 문서·표준 기준. 확인하지 못한 설명은 가정·모름으로 표시
