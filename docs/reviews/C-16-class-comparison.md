# C-16 클래스 비교

- `src/main`의 클래스 66개를 기존 서비스의 같은 역할 클래스와 비교한 결과. 기준과 예외 = ADR-018
- "이번에 고친 것"의 뜻: 설정 값, 생성자, `Code` 상수, record, 기동 시점, 라우트 비교, 작성 모양, `MapperUtil`, 오류 코드, 용어, 검토 반영 (개수 근거 = ADR-018 4-2절)
- 클래스와 메서드의 설명 주석(Javadoc)은 모든 클래스에 해당하는 승인된 예외라 표에 따로 적지 않음 (ADR-018 4-3절)
- "지금 다른 점"이 "없음"이면 기존과 같은 모양임. BM = `bond_market_making_order`, starter = `tradegene-starter`

| 위치 | 클래스 | 비교한 기존 클래스 | 이번에 고친 것 | 지금 다른 점과 이유 |
|---|---|---|---|---|
| `application/dto` | `AuthenticationVerifyUseCaseInput` | BM의 `…UseCaseInput` | `Code` 상수 | 승인된 예외: 토큰 칸에 `@ToString.Exclude` |
| `application/dto` | `AuthenticationVerifyUseCaseOutput` | BM의 `…UseCaseOutput` | 용어 | 없음 |
| `application/dto` | `CommonLoginResponse` | common `UserLoginResponse` | - | 승인된 예외: 토큰 칸에 `@ToString.Exclude` |
| `application/dto` | `UserLoginUseCaseInput` | common `UserLoginUseCaseInput` | 용어 | 승인된 예외: 비밀번호 칸에 `@ToString.Exclude` |
| `application/dto` | `UserLoginUseCaseOutput` | common `UserLoginUseCaseOutput` | - | 승인된 예외: 토큰 칸에 `@ToString.Exclude` |
| `application/ports/out` | `ApiReader` | BM의 `…Reader` | 작성 모양 | WebFlux: `Flux`를 돌려줌 |
| `application/ports/out` | `ApiStore` | BM의 `…Store` | 작성 모양 | WebFlux: `Mono`를 돌려줌 |
| `application/ports/in` | `AuthenticationUseCase` | BM `BondMarketMakingOrderUseCase` | 용어, 검토 반영 | WebFlux: `Mono`를 돌려줌 |
| `application/ports/out` | `CommonClient` | BM의 `…Client` | 작성 모양 | WebFlux: Feign 대신 WebClient라 인터페이스와 구현을 나눔 |
| `application/ports/out` | `RouteCacheStore` | common `ProductCacheStore` | 라우트 비교, 작성 모양 | 없음 |
| `application/ports/out` | `RouteReader` | BM의 `…Reader` | 라우트 비교, 검토 반영 | 없음 |
| `application/ports/in` | `RouteUseCase` | BM `BondMarketMakingOrderUseCase` | 작성 모양 | WebFlux: `Mono`를 돌려줌 |
| `application/ports/in` | `UserUseCase` | common `UserUseCase` | 용어 | WebFlux: `Mono`를 돌려줌 |
| `application/service` | `AuthenticationService` | BM `BondMarketMakingOrderService` | 작성 모양, `MapperUtil`, 검토 반영 | WebFlux: `Mono`를 돌려줌 |
| `application/service` | `RouteService` | BM `BondMarketMakingOrderService` | `Code` 상수, 작성 모양 | WebFlux: 직접 구독함. 승인된 예외: `@Slf4j(topic)` |
| `application/service` | `UserService` | common `UserService` | 작성 모양, `MapperUtil`, 검토 반영 | WebFlux: `Mono`를 돌려줌 |
| `domain/code` | `Code` | BM `Code` | `Code` 상수 | 없음 |
| `domain/dto` | `AuthenticationVerifyDomainServiceInput` | BM의 `…DomainServiceInput` | `Code` 상수 | 승인된 예외: 토큰 칸에 `@ToString.Exclude` |
| `domain/dto` | `AuthenticationVerifyDomainServiceOutput` | BM의 `…DomainServiceOutput` | 용어 | 없음 |
| `domain/dto` | `GatewayTokenIssueDomainServiceInput` | BM의 `…DomainServiceInput` | 용어 | 없음 |
| `domain/dto` | `GatewayTokenIssueDomainServiceOutput` | BM의 `…DomainServiceOutput` | - | 승인된 예외: 토큰 칸에 `@ToString.Exclude` |
| `domain/dto` | `RouteLoadDomainServiceOutput` | BM의 `…DomainServiceOutput` | 라우트 비교, 검토 반영 | 없음 |
| `domain/dto` | `UserLoginDomainServiceInput` | common `UserLoginDomainServiceInput` | 용어 | 승인된 예외: 비밀번호 칸에 `@ToString.Exclude` |
| `domain/dto` | `UserLoginDomainServiceOutput` | common `UserLoginDomainServiceOutput` | - | 승인된 예외: 토큰 칸에 `@ToString.Exclude` |
| `domain/model` | `Api` | BM의 엔티티 | - | WebFlux: JPA 대신 R2DBC 애너테이션 |
| `domain/service` | `AuthenticationDomainService` | BM `BondMarketMakingOrderDomainService` | 생성자, `Code` 상수, 작성 모양, 검토 반영 | 승인된 예외: 거절 사유를 `FailureReasonException`으로 넘김 |
| `domain/service` | `GatewayTokenDomainService` | common `JwtProvider` | 작성 모양, `MapperUtil`, 용어, 검토 반영 | 없음 |
| `domain/service` | `RouteDomainService` | common `ProductCacheDomainService` | 설정 값, `Code` 상수, 라우트 비교, 작성 모양, `MapperUtil`, 검토 반영 | WebFlux: `Mono`를 돌려줌. 승인된 예외: 잘못된 행을 모아 한 번에 알림 |
| `domain/service` | `UserDomainService` | common `UserDomainService` | `Code` 상수, 작성 모양, `MapperUtil`, 검토 반영 | WebFlux: `Mono`를 돌려줌 |
| `infrastructure/adapter/database` | `ApiReaderImpl` | BM의 `…ReaderImpl` | - | WebFlux: `Flux`를 돌려줌 |
| `infrastructure/adapter/database` | `ApiRepository` | BM의 `…Repository` | - | WebFlux: `R2dbcRepository`를 상속 |
| `infrastructure/adapter/database` | `ApiStoreImpl` | BM의 `…StoreImpl` | - | WebFlux: `Mono`를 돌려줌 |
| `infrastructure/adapter/dto` | `CommonLoginRequest` | common `UserLoginRequest` | 용어 | 승인된 예외: 비밀번호 칸에 `@ToString.Exclude` |
| `infrastructure/adapter/dto` | `UserLoginRequest` | common `UserLoginRequest` | 용어 | 승인된 예외: 비밀번호 칸에 `@ToString.Exclude` |
| `infrastructure/adapter/dto` | `UserLoginResponse` | common `UserLoginResponse` | - | 승인된 예외: 토큰 칸에 `@ToString.Exclude` |
| `infrastructure/adapter/gateway` | `AccessLogFilter` | 없음 (게이트웨이 필터) | record, 작성 모양 | WebFlux: `WebFilter`. 승인된 예외: `@Slf4j(topic)`, 본문을 기록하지 않음 |
| `infrastructure/adapter/gateway` | `JwtAuthenticationFilter` | common `JwtAuthenticationFilter` | `Code` 상수, `MapperUtil`, 검토 반영 | WebFlux: `GlobalFilter` |
| `infrastructure/adapter/gateway` | `RequestLog` | 없음 (접근 로그 한 줄의 값 묶음) | record | 없음 |
| `infrastructure/adapter/gateway` | `ReservedPathFilter` | 없음 (게이트웨이 필터) | 작성 모양 | WebFlux: `GlobalFilter` |
| `infrastructure/adapter/gateway` | `RouteCacheStoreImpl` | common `ProductCacheStoreImpl` | `Code` 상수, 라우트 비교 | WebFlux: Spring Cloud Gateway의 라우트 목록에 저장 |
| `infrastructure/adapter/gateway` | `RouteDeadlineFilter` | 없음 (게이트웨이 필터) | 설정 값 | WebFlux: `GlobalFilter` |
| `infrastructure/adapter/gateway` | `RouteLoadHealthIndicator` | 없음 (기존에 없는 기능) | - | 준비 상태에 첫 적재 여부를 넣음 |
| `infrastructure/adapter/gateway` | `RouteLoadRunner` | krx_bond_interface `InterfaceTypeReaderImpl` | 설정 값, 기동 시점 | 없음 |
| `infrastructure/adapter/gateway` | `RouteReaderImpl` | BM의 `…ReaderImpl` | 라우트 비교, 검토 반영 | WebFlux: Spring Cloud Gateway의 설정을 읽음 |
| `infrastructure/adapter/gateway` | `TraceIdFilter` | starter `WebInterceptor` | - | WebFlux: `WebFilter`. 값을 스레드 대신 요청에 붙임 |
| `infrastructure/adapter/gateway` | `WebSessionCookieResolver` | 없음 (화면 세션 쿠키) | `Code` 상수, 작성 모양 | WebFlux: `ServerHttpRequest`에서 읽음 |
| `infrastructure/adapter/proxy` | `CommonClientImpl` | BM의 `…Client` (Feign) | 설정 값, 용어, 검토 반영 | WebFlux: WebClient |
| `infrastructure/adapter/web` | `UserController` | common `UserController` | 작성 모양, `MapperUtil`, 용어 | WebFlux: `Mono`를 돌려줌. 승인된 예외: `RestControllerAop`를 두지 않음. 기존에 없는 기능: 켜고 끄기, `no-store` |
| `infrastructure/config` | `AuditConfig` | starter `BaseEntity`의 등록/수정 기록 | 작성 모양 | WebFlux: R2DBC auditing |
| `infrastructure/config` | `CorsConfig` | starter `WebMvcAutoConfiguration` | 설정 값 | WebFlux: `CorsWebFilter`. 허용 주소는 ADR-038 |
| `infrastructure/config` | `DatabaseConfig` | 없음 (기존은 Spring Boot 기본 설정) | 설정 값, 작성 모양 | WebFlux: R2DBC. 승인된 예외: DB 비밀번호를 `Environment`로 읽음 |
| `infrastructure/config` | `HttpClientConfig` | 없음 (기존은 Feign 설정) | 설정 값, 작성 모양 | WebFlux: WebClient |
| `infrastructure/config` | `JwtConfig` | common `JwtProvider` | 설정 값, 작성 모양, 용어 | 승인된 예외: 서명 키 4개를 `Environment`로 읽음 |
| `infrastructure/config` | `MetricsConfig` | 없음 (기존에 없는 기능) | - | 지표의 메서드 이름을 묶음 |
| `infrastructure/config` | `RouteConfig` | 없음 (게이트웨이 설정) | 설정 값, `Code` 상수, 작성 모양 | WebFlux: Spring Cloud Gateway 설정 |
| `base` | `BaseEntity` | starter `BaseEntity` | - | WebFlux: JPA 대신 R2DBC 애너테이션 |
| `exception` | `DomainException` | starter `DomainException` | - | 없음 |
| `exception` | `ErrorDto` | starter `ErrorDto` | - | 없음 |
| `exception` | `ErrorInfo` | starter `ErrorInfo` | 작성 모양, 오류 코드 | 게이트웨이 전용 코드 1xxx를 더함 (ADR-014) |
| `exception` | `FailureReasonException` | 없음 | 작성 모양 | 승인된 예외: 거절 사유를 접근 로그에만 남김 |
| `exception` | `GatewayErrorWebExceptionHandler` | starter `RestErrorHandler` | 작성 모양 | WebFlux: `ErrorWebExceptionHandler` |
| `utils` | `CommonUtil` | starter `CommonUtil` | 검토 반영 | 쓰는 메서드 2개만 둠 |
| `utils` | `MapperUtil` | starter `MapperUtil` | `MapperUtil` | 쓰는 메서드 1개만 둠 |
| `web` | `ApiResponse` | starter `ApiResponse` | - | 없음 |
| `web` | `RequestAttributes` | starter `WorkContextUtil` | 작성 모양 | WebFlux: 스레드에 값을 묶어 둘 수 없어 요청에 붙임 |
| `(맨 위)` | `ApiGatewayApplication` | BM `BondMarketMakingOrderApplication` | - | 없음 |
