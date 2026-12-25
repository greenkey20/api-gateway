# API Gateway

## 1. 정의 (Definition)

- 클라이언트 요청이 들어오는 공통 입구. 뒤쪽 여러 서비스 앞에 서서 요청을 알맞은 서비스로 전달(라우팅)하고, 모든 서비스에 공통으로 필요한 처리(인증·권한·사용량 제한·타임아웃·추적·로그)를 한곳에서 함
- 기본 구조는 Reverse Proxy(대신 받아 전달하고 응답을 돌려줌) + 공통 처리 필터
- 출처: microservices.io "Pattern: API Gateway / Backends for Frontends" (https://microservices.io/patterns/apigateway.html), Microsoft ".NET Microservices: Architecture for Containerized .NET Applications" 중 "The API gateway pattern versus the direct client-to-microservice communication" (https://learn.microsoft.com/dotnet/architecture/microservices/architect-microservice-container-applications/direct-client-to-microservice-communication-versus-the-api-gateway-pattern), Spring Cloud Gateway 공식 문서
  - 위 출처는 이번 작성 때 원문을 다시 열어 보지 않음 → 문장 단위 인용이 아니라 요지 정리

## 2. 왜 생겼나 (Why It Exists)

- 단일 서버 웹앱: 서버가 하나라서 그 서버가 곧 입구
  - 서버 안의 인증 필터(Spring Security 필터 체인, JWT 필터, Express 미들웨어 등)가 요청마다 토큰 확인·사용자 꺼내기·권한 확인을 함 → "한 서버 안의 게이트웨이" 역할
  - 앞단 Nginx·호스팅 서비스는 보통 경로 분배·TLS 종료만 함
  - 그래서 "API Gateway"라는 이름의 부품을 따로 의식할 일이 적음
- MSA(서비스 여러 개): 입구가 서비스 수만큼 늘어남
  - 클라이언트가 서비스마다 주소·인증 방식을 알아야 함
  - 공통 처리를 서비스마다 각자 붙이면 구현이 어긋나고, 바꿀 때 모든 서비스를 재배포해야 함
  - → 공통 입구 하나를 앞에 세워 공통 처리를 모으자는 것이 게이트웨이 패턴
- 핵심: 게이트웨이 자체가 필수인 것은 아님. 필수인 것은 "어딘가에서 신원을 검증하는 것" (6절 대안 ①·②)

## 3. 작동 원리 (How It Works)

- 요청 처리 순서 (일반형)
  1. 경로·메서드·헤더로 어느 route(하위 서비스)인지 고름 (Spring Cloud Gateway = route·predicate)
  2. 앞 필터: `trace_id` 부여 → 토큰 검증 → 신원 헤더 재작성 → 권한·사용량 제한 확인
  3. 하위 서비스로 전달 (타임아웃·서킷 브레이커)
  4. 뒤 필터: 응답 헤더 추가(`trace_id`), 접근 로그·지표 기록
- 라우트(route): "이 주소로 온 요청은 저 서비스로 보낸다"는 규칙 한 건. 조건, 고칠 것, 보낼 곳으로 이루어짐

  ```properties
  spring.cloud.gateway.server.webflux.routes[0].id=bond-order
  spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/app/bond-order/**
  spring.cloud.gateway.server.webflux.routes[0].filters[0]=StripPrefix=2
  spring.cloud.gateway.server.webflux.routes[0].uri=http://bond-order:8000
  ```

  - 뜻: `/app/bond-order/`로 시작하면, 앞의 두 칸(`/app/bond-order`)을 떼고, `http://bond-order:8000`으로 보냄
  - 설정 파일에 적어도 됨. 바꾸려면 다시 배포해야 하므로, API가 많아지면 DB로 옮겨 실행 중에 바꾸게 함 (P4-4)
- 신뢰 경계: 하위 서비스가 게이트웨이가 넣어 준 신원 헤더를 믿으려면 두 조건이 함께 필요
  - 게이트웨이가 외부에서 들어온 같은 이름의 헤더를 지우고 검증 결과로 다시 채움 (덮어쓰기)
  - 하위 서비스로 게이트웨이를 거치지 않고 들어오는 경로가 없음 (직접 접근 차단)
  - 둘 중 하나라도 빠지면 "헤더를 믿는 구조"가 그대로 남음
- 앞단 제품과의 관계: Kong·Envoy·Nginx 같은 ingress 제품도 게이트웨이 기능(플러그인)을 갖고 있음. 제품이 있는 것과 그 기능을 인증에 쓰는 것은 별개 → 경로 분배만 쓰면 인증 위치는 여전히 없음

## 4. 이 프로젝트 적용 (Tradegene Application)

- 신뢰 경계 재설계: 앞단은 경로 분배만 하고 있어 인증·권한·한도를 넣을 공통 위치가 없었음 → 기존 서비스 코드를 바꾸지 않고 앞에 세우는 독립 모듈로 결정 (ADR-003)
- 공통 라이브러리에 검증을 넣는 대안(6절 ①)은 전체 서비스 재배포가 필요해 고르지 않음 (ADR-003, ADR-004)
- 신원 헤더는 항상 지우고 검증한 토큰 값으로 다시 채움, 작업 대상 헤더는 그대로 전달 (ADR-005, 모듈 `CLAUDE.md` 3절)
- 구현 방식 = Spring Cloud Gateway Server WebFlux (ADR-001)
- 게이트웨이 전용 주소로 들어온 요청만 처리, 기존 주소는 그대로. 조회와 주문을 구분하지 않고 서비스 단위로 연결 (ADR-032, 라우트는 P3-6 예정). 직접 접근 차단은 운영 적용 협의 항목 (1/8 이후)

## 5. 관련 코드 (Code Reference)

- 클래스: `ReservedPathFilter` (예약 경로 전달 차단), `JwtAuthenticationFilter` (토큰 확인, 신원 헤더 교체). 둘 다 `infrastructure/adapter/gateway`
- 설정: `build.gradle` `implementation 'org.springframework.cloud:spring-cloud-starter-gateway-server-webflux'`. 서버용 라우트 설정은 P3-6 예정
- 테스트: `ReservedPathFilterTest`, `CommonJwtAuthenticationTest`, `AuthJwtAuthenticationTest`

## 6. 대안과 비교 (Alternatives and Trade-offs)

| 방법 | 장점 | 단점 |
|---|---|---|
| ① 서비스마다 토큰 검증 (공통 라이브러리 필터) | 추가 홉 없음, 서비스가 직접 신원을 확인 → 직접 접근돼도 안전 | 검증 규칙을 바꿀 때 모든 서비스 재배포, 라이브러리를 안 쓰는 서비스는 빠짐, 사용량 제한·추적 같은 공통 처리는 따로 필요 |
| ② 한 입구(게이트웨이)에서 검증 | 공통 처리를 한곳에서 바꿈, 서비스 코드 변경 없음 | 추가 홉(지연), 게이트웨이 장애 = 전체 장애 → 여러 대 운영 필요, 직접 접근 차단이 함께 있어야 의미 있음 |
| ①+② 함께 (게이트웨이 검증 + 서비스도 서명된 신원 확인) | 다층 방어 | 구현·운영 부담이 가장 큼 |
| 앞단 제품 플러그인 (Kong·Envoy) | 별도 애플리케이션 없음 | 사이트마다 앞단 제품이 다르면 플러그인을 따로 만들어야 함, 사용자 조회 같은 애플리케이션 로직이 어려움 |
| BFF (Backend for Frontend) | 화면별로 맞춘 입구, 브라우저에 토큰을 두지 않을 수 있음 | 화면 종류마다 BFF가 늘어남, 공통 처리가 다시 흩어질 수 있음 |

## 7. 실패 시나리오 (Failure Scenarios) — 어떻게 실패하고 어떻게 복구하나

- 구현 전. 설계 단계에서 예상한 것만 적음 (가정)

| 상황 | 증상 | 대응 (설계) |
|---|---|---|
| 게이트웨이를 거치지 않는 직접 경로가 남음 | 게이트웨이 검증을 우회해 헤더를 그대로 보낼 수 있음 | 운영 적용 때 직접 접근 차단을 전환 절차에 포함 |
| 게이트웨이가 외부 신원 헤더를 덮어쓰지 않고 "없을 때만 채움" | 외부에서 넣은 값이 그대로 하위 서비스로 감 | 항상 지우고 다시 채움 + 위조 헤더 로컬 테스트 |
| 게이트웨이 인스턴스 1대 장애 | 게이트웨이 경로 전체 실패 | 운영은 2대 이상, 개발 단계는 기존 경로로 우회 (기존 경로를 없애지 않음) |
| 이벤트 루프에서 블로킹 호출 | 전체 요청 지연 | WebClient·R2DBC·Reactive Redis만 사용, BlockHound 테스트 |

## 8. 면접 설명 (Interview Explanation) — 3년 차 서버 개발자 수준 요약

- "단일 서버에서는 Spring Security 필터가 입구 역할을 하니 게이트웨이를 따로 의식할 일이 없습니다. MSA에서는 입구가 서비스 수만큼 생기기 때문에, 서비스마다 토큰을 검증하거나 한 입구에서 검증하거나 둘 중 하나는 꼭 있어야 합니다. 저희는 앞단 제품이 경로 분배만 하고 있어 인증 위치가 없었고, 공통 라이브러리에 넣으면 전체 서비스를 재배포해야 해서, 기존 코드를 바꾸지 않는 독립 게이트웨이를 앞에 세웠습니다. 게이트웨이는 외부 신원 헤더를 항상 지우고 검증한 토큰 값으로 다시 채우는데, 이게 의미가 있으려면 게이트웨이를 거치지 않는 직접 경로도 함께 막아야 한다는 점을 운영 전환 조건으로 두었습니다."

## 9. 관련 용어 (Related Terms)

- Reverse Proxy, JWT, Authentication/Authorization, 신뢰 경계(Trust Boundary), BFF(Backend for Frontend), Ingress, Spring Cloud Gateway
