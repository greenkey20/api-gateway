# JWT (JSON Web Token)

## 1. 정의 (Definition)

- 헤더·본문(클레임)·서명 세 부분을 `.`으로 이은 문자열. 각 부분은 Base64URL로 인코딩됨 (RFC 7519)
- 서명(JWS, RFC 7515)이 있어 받은 쪽이 같은 키로 서명을 다시 계산해 위조 여부를 확인함. 본문은 암호화되지 않음 → 누구나 읽을 수 있음
- 서명: 내용과 비밀 키로 계산한 값. 내용이 한 글자라도 바뀌면 값이 달라지고, 키가 없으면 맞는 값을 만들 수 없음
- JWS와 JWE (RFC 7515, RFC 7516)

  | | JWS | JWE |
  |---|---|---|
  | 하는 일 | 서명 (바뀌었는지 확인) | 암호화 (내용을 숨기고, 바뀌었는지도 확인) |
  | 키 없이 내용을 읽을 수 있나 | 읽을 수 있음 | 읽을 수 없음 |
  | 점으로 나뉜 조각 | 3개 | 5개 |
  | 여기서 쓰는 곳 | common 토큰, auth 토큰, 게이트웨이 토큰 | 웹 세션 쿠키 `next-auth.session-token` |

## 2. 왜 생겼나 (Why It Exists)

- 서버가 세션 저장소를 매번 조회하지 않고도 "이 요청을 보낸 사람이 누구인지"를 토큰만으로 확인하기 위함
- 여러 서비스가 같은 토큰을 받아 각자 검증할 수 있음 (MSA에서 많이 씀)

## 3. 작동 원리 (How It Works)

- 헤더: `alg`(서명 알고리즘)·`kid`(키 식별자)·`zip`(본문 압축) 등
- 본문: 클레임 = 이름-값 항목. 등록된 이름 + 발급처가 정한 이름(예 `userId`)

  | 이름 | 약자 풀이 | 뜻 |
  |---|---|---|
  | `iss` | Issuer | 발급자 |
  | `sub` | Subject | 토큰의 주인 |
  | `jti` | JWT ID | 토큰 고유 번호. 토큰을 하나씩 취소할 때 씀 |
  | `iat` | Issued At | 발급 시각 |
  | `exp` | Expiration Time | 만료 시각 |

- 서명: HMAC(HS256·HS384·HS512)은 발급·검증이 같은 비밀 키를 씀. 키 길이는 해시 길이 이상이어야 함 (HS256 = 32바이트, HS384 = 48바이트, HS512 = 64바이트, RFC 7518 3.2)
- 검증 순서(일반): 형식 → 서명 → 만료 → 기대한 클레임
- 함정 (RFC 8725 "JWT Best Current Practices")
  - 알고리즘 혼동: 헤더 `alg`를 그대로 믿으면 `alg none`(서명 없음)이나 다른 알고리즘 토큰을 받아 줌 → 서버가 허용 알고리즘을 정해야 함 (3.1)
  - 압축: `zip` 본문을 풀다가 자원을 크게 쓸 수 있음 (3.6)
  - `exp`가 없는 토큰은 라이브러리에 따라 영구 유효로 취급될 수 있음
- Bearer 전달: `Authorization: Bearer <토큰>` (RFC 6750). 가진 사람이 곧 권한자 → 로그·응답에 남기면 안 됨

## 4. 이 프로젝트 적용 (Tradegene Application)

- 발급처 3곳(common HS512, auth HS256, 게이트웨이 HS384)의 토큰을 게이트웨이가 검증하고 신원 헤더(`user_id`·`employee_number`)를 검증 값으로 덮어씀 → 하위 서비스는 게이트웨이를 믿음
- common 검증 (P3-1): HS512만 허용, `zip` 거절, `exp` 필수, 시각 오차 0, `iss` 있으면 거절(auth 토큰 구분), `sub`·`userId` 모양 검사. 실패는 모두 401 `1001`, 사유는 응답에 넣지 않음
- auth 검증 (P3-2): HS256만 허용, `zip` 거절, `exp` 필수, 시각 오차 0, `iss` = `jwt.auth.issuer` 필수(ADR-031), `sub` = 0보다 큰 long. 사번 조회(P3-3) 전에는 검증을 통과해도 401
- Bearer는 서명 확인 전 헤더 `alg`로 경로만 고르고(HS512 → common, HS256 → auth, HS384 → 게이트웨이), 고른 `JwtParser`가 다시 강제 (ADR-030)
- 개발·테스트·운영 설정 파일상 common과 auth의 키가 같음 → 알고리즘 고정과 `iss` 규칙(common은 있으면 거절, auth는 필수)이 두 토큰을 서로 오인하지 않게 하는 장치
- 게이트웨이 토큰 (P3-6): Python SDK가 로그인하면 게이트웨이가 HS384로 서명한 10시간 토큰을 발행함. 검증은 HS384만 허용, `iss` = `api-gateway` 필수, 나머지는 common과 같음. 이유와 한계 = ADR-033
- 화면은 JWT를 직접 보내지 않음. 로그인 때 Next 서버가 common의 JWT를 받지만 그 뒤에는 쓰지 않고, 따로 만든 웹 세션 쿠키(JWE)를 씀 (`docs/ai-context/auth.md` 1.7절)
- 라이브러리 = common·auth와 같은 jjwt 0.11.5 (ADR-027), 필터 = 전역 필터 1개 (ADR-028), 규칙 전체 = `guide/authentication.md`

## 5. 관련 코드 (Code Reference)

- 클래스 (`commandservice` 아래)
  - `infrastructure/adapter/gateway/JwtAuthenticationFilter`: 자격 증명·출처 고르기(`_resolveCredential`), 사용자 ID나 로그인 아이디가 없는 신원 거절(`_validIdentity`), 헤더 교체(`_setForwardExchange`·`_setForwardCookie`)
  - `infrastructure/config/JwtConfig`: `commonJwtParser`(HS512)·`authJwtParser`(HS256·`requireIssuer`)·`gatewayJwtParser`(HS384·`requireIssuer`), 서명 키 `gatewayJwtKey`. 공통 = 키 길이 검사 `_hmacKey`, 알고리즘 고정 `FixedAlgorithmKeyResolver`, `zip` 거절, 시각 오차 0 (`_parserBuilder`)
  - `domain/service/AuthenticationDomainService`: 출처별 분기, Bearer 헤더 `alg` 읽기(`_readHeaderAlgorithm`), `_parseClaims`(라이브러리 예외 → 1001), common·auth·게이트웨이 클레임 검사. `JwtParser` 빈 3개는 필드 이름과 같은 빈으로 주입됨 (`@RequiredArgsConstructor`)
  - `domain/service/GatewayTokenDomainService`: 게이트웨이 토큰 서명. jjwt 0.11.5는 서명할 때마다 jar 파일을 읽어 이벤트 루프를 막음 → JSON 변환기를 직접 넘김 (`serializeToJsonWith`)
  - 검증 쪽 JSON 변환기는 첫 사용 때 잠금을 잡고 준비됨 → 첫 요청이 겹치면 이벤트 루프가 기다림. 기동할 때 미리 준비함 (`JwtConfig._prepare`, `AuthenticationDomainService.HEADER_READER`)
  - 웹 세션 쿠키(JWE): `JwtConfig.webSessionDecrypter`(키 만들기), `WebSessionCookieResolver`(조각 잇기), `AuthenticationDomainService`의 `SESSION` 갈래(해독, 만료, 신원)
  - `domain/code/Code`의 `TOKEN_SOURCE_…`: 출처 COMMON·AUTH·GATEWAY·SESSION·BEARER. 모르는 값은 마지막에 1001로 거절함
- 설정: `jwt.common.secret`·`jwt.auth.secret`·`jwt.auth.issuer`·`jwt.gateway.secret` (`application-<프로필>.properties`에 값, `guide/configuration.md` 2-3절)
- 테스트
  - `CommonJwtAuthenticationTest`: AUTH-001·003·004·005·008·009·019, 자격 증명 순서, 클레임 누락
  - `AuthenticationDomainServiceTest`: 클레임 조합
  - `JwtConfigTest`: 키 없음·짧음, auth issuer 없음·빈 값 → 기동 실패, 라이브러리 기본 동작 관찰 (기본 파서는 같은 키의 HS256·`exp` 없는 토큰·압축 토큰을 통과시킴 → 이 설정은 거절)
  - `AuthJwtAuthenticationTest`: AUTH-006·007·010, Bearer 헤더 `alg` 판별 (HTTP)
  - `AuthenticationDomainServiceTest`: auth 클레임, 키가 다를 때·같을 때 교차 거절, Bearer 경로
  - `GatewayTokenDomainServiceTest`: 발급한 토큰의 클레임 6개, 10시간, `jti`가 매번 다름
  - `GatewayJwtAuthenticationTest`: 게이트웨이 토큰의 만료, 변조, 다른 키, `iss`, common·auth와 교차 거절
  - `SessionCookieAuthenticationTest`: 웹 세션 쿠키의 통과와 거절, 조각, 인증 순서

## 6. 대안과 비교 (Alternatives and Trade-offs)

- 세션 + 저장소 조회: 즉시 무효화가 쉬움, 매 요청 조회 필요. 기존 시스템이 JWT를 쓰므로 해당 없음
- 비대칭 서명(RS256·ES256): 검증 쪽은 공개 키만 있으면 됨 → 키 유출 위험이 줄어듦. 기존 발급처가 HMAC이라 바꾸려면 발급처 변경 필요 (1/8 이후 검토 대상)
- 라이브러리 비교 = ADR-027

## 7. 실패 시나리오 (Failure Scenarios)

| 상황 | 동작 | 복구 |
|---|---|---|
| 키 줄 없음·값 비어 있음·64바이트 미만 | 게이트웨이 기동 실패 (오류 문구에 설정 키 이름만) | 키 값을 넣고 다시 배포 (`guide/runbook.md` 5절) |
| common 키만 바뀜 | 모든 common 토큰 401 | common·auth·게이트웨이 키를 함께 맞춤 |
| 만료 토큰 (토큰 1시간, 쿠키 1일) | 401 → 화면이 다시 로그인 | — |
| 서버 간 시각 차이 | 만료 직전 토큰이 몇 초 일찍 거절될 수 있음 (오차 허용 0) | 서버 시각 동기화 확인 |
| 위조 신원 헤더 | 검증 값으로 덮어씀 | — |
| auth 키·issuer 줄 없음·빈 값·키 32바이트 미만 | 기동 실패 (문구에 설정 키 이름만) | auth 같은 프로필 값(issuer는 auth 코드 상수)을 넣고 다시 배포 |
| auth가 issuer 상수를 바꿈 | 모든 auth 토큰 401 (fail closed) | `jwt.auth.issuer`를 같은 값으로 맞춤 (ADR-031) |
| 헤더 `alg`만 바꾼 토큰 (alg 혼동 시도) | 고른 `JwtParser`의 고정 알고리즘·`iss` 규칙에 걸려 401 | — |
| 게이트웨이 키를 바꿈 | 이미 발급한 게이트웨이 토큰이 모두 401 | SDK가 다시 로그인 |
| 화면의 `NEXTAUTH_SECRET`만 바꿈 | 화면에서 온 요청이 모두 401 | `jwt.web-session.secret`을 같은 값으로 맞춤 |
| 로그인 뒤 계정을 정지하거나 비밀번호를 바꿈 | 이미 준 게이트웨이 토큰은 10시간까지 통과 | 급하면 게이트웨이 키 교체 (전체 무효). 하나씩 취소는 L-2 |
| 사번 조회 전 auth 토큰 (P3-3 전) | 검증을 통과해도 401 (사번 없음 → 대체값 금지) | P3-3에서 사번 조회로 바꿈 |

## 8. 면접 설명 (Interview Explanation)

- "게이트웨이에서 JWT를 검증하고 하위로는 검증된 신원만 헤더로 넘겼습니다. 토큰 헤더의 알고리즘을 믿지 않고 HS512만 허용했는데, 발급처가 둘이라 다른 발급처 토큰이 섞여 들어와도 확실히 구분하기 위해서였습니다. 라이브러리 기본 동작이 `exp` 없는 토큰과 같은 키의 다른 알고리즘 토큰을 통과시키는 것을 테스트로 먼저 확인하고, 그 경우를 직접 막는 테스트를 넣었습니다."

## 9. 관련 용어 (Related Terms)

- 클레임, Bearer 토큰, HMAC, 알고리즘 고정, 시각 오차 허용, 압축 폭탄, Fail closed, Sanitize (`docs/glossary.md`)
