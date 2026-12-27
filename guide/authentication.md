# 인증과 신원 헤더

- 게이트웨이가 하위 서비스로 넘기는 요청을 어떻게 인증하고 신원 헤더를 어떻게 바꾸는지 적습니다.
- 설계 배경 = [architecture.md](architecture.md), 키 설정 = [configuration.md](configuration.md) 2-3절, 오류 코드 = [api.md](api.md).
- 상태: common, auth, 게이트웨이 토큰 검증, SDK 로그인, 화면의 웹 세션 쿠키 확인 구현됨 (P3-1, P3-2, P3-6, P3-7). auth 토큰의 로그인 아이디 조회는 미구현 (P3-3) → 그 전까지 auth 토큰은 검증을 통과해도 401. 관리 API는 common Bearer 토큰 확인까지 구현됨, 역할 확인은 미구현 (6절, ADR-010).

## 1. 발급처

| 발급처 | 전달 방법 | 서명 | 클레임 | 상태 |
|---|---|---|---|---|
| common | `Authorization: Bearer <토큰>` 또는 쿠키 `test_token` | HS512 | `sub`(로그인 아이디)·`userId`(사용자 ID 문자열)·`roles`·`iat`·`exp`, `iss` 없음 | 구현됨 |
| auth | `Authorization: Bearer <토큰>` 또는 쿠키 `jwt_token` | HS256 | `sub`(= common `userId`)·`iss`·`iat`·`exp`, 로그인 아이디·역할 없음 | 토큰 검증 구현됨. 로그인 아이디 조회(P3-3) 전에는 검증을 통과해도 401 |
| 게이트웨이 | `Authorization: Bearer <토큰>`만. 쿠키로는 받지 않음 | HS384 | `iss`(`api-gateway`), `sub`(로그인 아이디), `userId`(사용자 ID 문자열), `jti`, `iat`, `exp`(발급 10시간 뒤) | 구현됨 (ADR-033) |
| 화면 (NextAuth) | 쿠키 `next-auth.session-token`(HTTPS면 앞에 `__Secure-`)만. 크면 `.0`, `.1`로 나뉘어 옴 | 서명이 아니라 암호화 (JWE, `dir` + `A256GCM`) | `user_id`(숫자), `username`(로그인 아이디), `iat`, `exp` | 구현됨 (ADR-035) |

- common과 auth의 토큰 헤더 `kid`가 같아 kid로 발급처를 구분할 수 없습니다. 게이트웨이는 쿠키 이름·서명 알고리즘·`iss` 유무로 구분합니다.
- 개발·테스트·운영 설정 파일에서 common과 auth의 서명 키가 같습니다. 그래서 두 가지로 서로 오인하지 않게 합니다: 알고리즘 고정(common = HS512만, auth = HS256만), `iss` 규칙 반대(common은 `iss`가 있으면 거절, auth는 `iss`가 꼭 기대값이어야 함). 실제 운영 값이 같은지는 모르므로 설정 키를 발급처별로 나눕니다.
- Bearer는 이름이 없으므로 서명 확인 전에 토큰 헤더의 `alg`로 경로만 고릅니다: `HS512` → common 규칙, `HS256` → auth 규칙, `HS384` → 게이트웨이 규칙, 그 밖이나 헤더를 읽을 수 없으면 401. 고른 뒤에는 그 발급처 규칙이 알고리즘·서명·`iss`를 다시 검사하므로 `alg`만 바꾼 토큰은 통과하지 못합니다 (ADR-030).

## 2. 적용 범위

- 게이트웨이 라우트로 하위 서비스에 넘기는 모든 요청에 적용합니다 (전역 필터 `JwtAuthenticationFilter`, ADR-028). 인증을 건너뛰는 라우트는 없습니다.
- 예약 경로(`/admin`·`/api`·`/metrics`)는 예약 경로 필터가 먼저 404로 막으므로 이 필터까지 오지 않습니다.
- 게이트웨이 자신의 지표·헬스(`/metrics/...`)와 SDK 로그인(`POST /api/user/login`)은 라우트를 거치지 않아 대상이 아닙니다. 관리 API(`/api/...`)는 다른 필터가 확인합니다 (6절).
- `/app/common/api/user/login`은 라우트이므로 토큰이 필요합니다.

## 3. 처리 순서

1. 자격 증명 고르기 (ADR-011)

   | 들어온 것 | 결과 |
   |---|---|
   | `Authorization` 헤더 1개, `Bearer ` + 값 | 그 토큰으로 검증 (쿠키는 보지 않음) |
   | `Authorization`이 Bearer 형식이 아님 (`Basic`·소문자 `bearer`·`Bearer ` 뒤가 빈 값 등) | 401, 쿠키로 내려가지 않음 |
   | `Authorization` 헤더 2개 이상 | 401 |
   | `Authorization` 없음, 웹 세션 쿠키 있음 | 세션 규칙으로 검증. 실패하면 401이고 `test_token`, `jwt_token`으로 내려가지 않음 |
   | 웹 세션 쿠키가 중복, 조각이 빠짐, 한 덩어리와 조각이 함께 옴, 두 이름이 함께 옴, 조각 6개 이상 | 401 |
   | `Authorization` 없음, `test_token` 쿠키 1개 | 그 토큰으로 검증 (값이 따옴표로 감싸져 있으면 따옴표를 뺀 값) |
   | `Authorization` 없음, `test_token`과 `jwt_token`이 함께 | 401 |
   | `Authorization` 없음, `jwt_token` 쿠키 1개 | 그 토큰으로 auth 규칙 검증 (로그인 아이디 조회 전이라 통과해도 401) |
   | 같은 이름 쿠키(`test_token` 또는 `jwt_token`)가 2개 이상 | 401 |
   | 두 쿠키 없이 다른 이름 쿠키만 | 401 |
   | 아무것도 없음 | 401 |

2. 토큰 검증 (common)

   | 검사 | 실패하면 |
   |---|---|
   | 서명 (HS512, 키 = `jwt.common.secret`) | 401 |
   | 헤더 `alg`가 정확히 `HS512` (`none`·HS256·RS256 등은 서명이 맞아도 거절) | 401 |
   | 헤더 `zip`(압축) 없음 | 401 |
   | `exp` 있음, 지나지 않음 (시각 오차 허용 0) | 401 |
   | `iss` 없음 | 401 |
   | `sub` = 비어 있지 않은 문자열, 제어 문자 없음 | 401 |
   | `userId` = 숫자만 든 문자열, long 범위, 0보다 큼 | 401 |

   토큰 검증 (auth)

   | 검사 | 실패하면 |
   |---|---|
   | 서명 (HS256, 키 = `jwt.auth.secret`) | 401 |
   | 헤더 `alg`가 정확히 `HS256` (HS512·`none` 등은 서명이 맞아도 거절) | 401 |
   | 헤더 `zip`(압축) 없음 | 401 |
   | `exp` 있음, 지나지 않음 (시각 오차 허용 0) | 401 |
   | `iss` 있음, `jwt.auth.issuer`와 같음 | 401 |
   | `sub` = 숫자만 든 문자열, long 범위, 0보다 큼 → `user_id` (JSON 숫자 `sub`는 거절) | 401 |
   | 로그인 아이디 있음 (P3-3 전에는 auth 토큰에 로그인 아이디가 없어 항상 거절) | 401 |

   토큰 검증 (게이트웨이)

   | 검사 | 실패하면 |
   |---|---|
   | 서명 (HS384, 키 = `jwt.gateway.secret`) | 401 |
   | 헤더 `alg`가 정확히 `HS384` | 401 |
   | 헤더 `zip`(압축) 없음 | 401 |
   | `exp` 있음, 지나지 않음 (시각 오차 허용 0) | 401 |
   | `iss` = `api-gateway` | 401 |
   | `sub`, `userId` = common 토큰과 같은 규칙 | 401 |

   세션 쿠키 확인 (화면)

   | 검사 | 실패하면 |
   |---|---|
   | 해독 (키 = `jwt.web-session.secret`에서 만든 32바이트 키) | 401 |
   | 암호 방식이 정확히 `dir` + `A256GCM`, 압축 없음 | 401 |
   | `exp`와 `iat` + 10시간 중 먼저 오는 때가 지나지 않음 (15초 허용) | 401 |
   | `iat`가 미래가 아님 (15초 허용) | 401 |
   | `user_id` = 0보다 큰 정수, `username` = 비어 있지 않은 문자열, 제어 문자 없음 | 401 |

   화면 주소 확인 (ADR-038)

   | 들어온 것 | 결과 |
   |---|---|
   | `Origin`이 `gateway.cors.allowed-origins`에 없음 (모든 요청, 인증보다 먼저) | 403 (본문 없음) |
   | 세션 쿠키로 온 POST나 웹소켓에 `Origin`이 없음 (세션을 풀기 전에 봄 → 만료나 변조된 세션이어도 403) | 403 `1002` |
   | Bearer로 온 요청에 `Origin`이 없음 (SDK) | 통과 |

3. 하위로 보낼 요청 고치기

   | 헤더 | 처리 |
   |---|---|
   | `user_id` | 들어온 값(대소문자 변형·중복 포함)을 모두 지우고 `userId` 1개로 채움. 숫자로 읽은 값을 다시 문자열로 씀 (`007` → `7`) |
   | `employee_number` | 들어온 값을 모두 지우고 `sub` 1개로 채움 |
   | `entity_id`·`portfolio_id` | 그대로 전달 (화면이 바꾸는 작업 대상 값) |
   | `Authorization` | 지움 |
   | `HTTP_CLIENT_IP` | 지움 (common과 auth가 로그인 이력의 접속 IP로 저장하는 값이라 꾸미지 못하게 함) |
   | `Connection` | `Upgrade`만 남김 (웹소켓 연결에 필요). Spring Cloud Gateway가 여기에 적힌 이름의 헤더를 지우므로, 신원 헤더와 `trace_id`가 빠지지 않게 함 |
   | `Cookie` | 프레임워크가 읽어 낸 쿠키 목록(토큰을 고를 때와 같은 기준)에서 `test_token`·`jwt_token`·웹 세션 쿠키(조각 포함)만 빼고 나머지로 다시 만듦 (한 줄, 이름이 다른 쿠키끼리 순서는 유지하지 않음, 형식이 잘못돼 읽히지 않은 조각은 보내지 않음, 따옴표로 감싼 값은 따옴표가 빠진 채 감 (`keep="x"` → `keep=x`)). 남는 쿠키가 없으면 헤더를 지움 |

- API 권한은 업무 데이터 소유 확인을 대신하지 않습니다. 조직·포트폴리오 권한 확인은 하위 서비스 책임입니다.

## 4. 실패 응답

- 화면 주소 확인(3절)에 걸린 요청과 관리 API를 다른 자격 증명으로 부른 요청(6절)만 403이고, 모든 인증 실패는 HTTP 401, `{"status":"error","content":{"errorCode":"1001","errorMessage":"인증에 실패했습니다.","extraMessage":"인증에 실패했습니다."}}` 하나입니다. 실패 사유(만료·서명 불일치 등)는 응답에 넣지 않습니다.
- 하위 서비스는 호출하지 않습니다.
- 로그: 전역 예외 처리기가 WARN 한 줄(메서드·경로·코드)만 남깁니다. 토큰·쿠키·클레임은 남기지 않습니다. `LOG_LEVEL`이 `ERROR`이면 이 줄은 보이지 않습니다.
- 실패 사유는 접근 로그의 `reason` 칸에 남습니다 ([architecture.md](architecture.md) 3-4절).

  | `reason` | 뜻 |
  |---|---|
  | `TOKEN_MISSING` | 토큰이 없거나 빈 값. 관리 API를 쿠키만으로 부름 (403 `1002`) |
  | `CREDENTIAL_DUPLICATED` | `Authorization`이나 토큰 쿠키가 둘 이상. 세션 쿠키가 겹침 (같은 이름, 두 이름, 조각과 한 덩어리) |
  | `AUTHORIZATION_INVALID` | `Authorization`이 `Bearer <토큰>` 모양이 아님 |
  | `TOKEN_MALFORMED` | 토큰을 읽을 수 없음 (형식, 인코딩, 압축). 세션 쿠키의 이름이나 조각이 틀림 |
  | `ALGORITHM_NOT_ALLOWED` | 허용하지 않는 서명, 암호 알고리즘이거나 서명이 없음 |
  | `SIGNATURE_INVALID` | 서명 불일치. 세션 쿠키를 풀지 못함 (다른 키, 변조, 마지막 조각이 빠짐) |
  | `TOKEN_EXPIRED` | 만료 |
  | `ISSUER_INVALID` | 발급자(`iss`)가 규칙과 다름. 관리 API를 auth 토큰이나 게이트웨이 토큰으로 부름 (403 `1002`) |
  | `CLAIM_INVALID` | 만료 시각, 로그인 아이디, 사용자 ID가 없거나 모양이 다름. 아직 유효하지 않은 토큰(`nbf`)도 포함 |
  | `EMPLOYEE_NUMBER_MISSING` | 검증은 통과했으나 로그인 아이디를 알 수 없음 (auth 토큰) |
  | `ORIGIN_MISSING` | 세션 쿠키로 온 POST나 웹소켓에 `Origin`이 없음 (403 `1002`) |
  | `VERIFICATION_ERROR` | 그 밖의 검증 실패 |

- 로그인 거절(401)은 common이 사유를 구분해 주지 않아 `reason`이 `-`입니다. 입력한 로그인 아이디도 남기지 않습니다.

## 5. SDK 로그인과 게이트웨이 토큰

1. SDK가 `POST /api/user/login`으로 로그인 아이디와 비밀번호를 보냅니다 (요청과 응답 = [api.md](api.md)).
2. 게이트웨이가 common의 `/api/user/login`을 한 번 부릅니다. 연결 1초, 전체 5초까지만 기다립니다.
3. common이 준 `test_token`을 위 3절의 common 규칙으로 확인합니다. 확인되지 않으면 게이트웨이 토큰을 발행하지 않습니다.
4. 그 토큰의 `sub`와 `userId`로 게이트웨이 토큰을 새로 만들어 응답 본문에 담습니다. common 토큰은 버리고 SDK에 주지 않습니다.

- 사용자 IP: 게이트웨이에 실제로 접속한 주소가 IPv4이면 `HTTP_CLIENT_IP`로 common에 넘깁니다 (기존 화면과 같은 헤더, common이 로그인 이력에 저장). 밖에서 보낸 `HTTP_CLIENT_IP`와 `X-Forwarded-*`는 꾸밀 수 있어 쓰지 않습니다 (`server.forward-headers-strategy=none`).
- 발급한 토큰은 10시간 동안 유효합니다. 그 사이 계정을 정지하거나 비밀번호를 바꿔도 이미 준 토큰은 통과합니다. 급할 때는 `jwt.gateway.secret`을 바꿔 모든 게이트웨이 토큰을 무효로 만듭니다 ([runbook.md](runbook.md) 5절).
- 로그인한 사용자는 연결된 서비스의 API를 모두 부를 수 있습니다. 역할별 API 권한은 미구현입니다 (P4).
- 비밀번호와 토큰은 로그에 남기지 않습니다.

## 6. 관리 API 인증

- `gateway.admin.enabled`가 `true`일 때만 관리 API와 이 필터가 만들어집니다. 기본은 꺼져 있어 404 `1003`입니다.
- `/api/`로 시작하는 모든 경로에 걸립니다. SDK 로그인(`/api/user/login`)만 뺍니다. 퍼센트 인코딩(`/%61pi/...`)이나 `;`를 넣어 다르게 적은 경로도 컨트롤러가 같은 경로로 보면 막습니다.
- 토큰은 `Authorization: Bearer <common 토큰>`으로만 받습니다. 쿠키는 다른 웹 페이지가 시킨 요청에도 붙으므로 받지 않습니다.

| 들어온 것 | 결과 |
|---|---|
| 유효한 common Bearer 토큰 (쿠키가 함께 있어도 Bearer만 봄) | 통과 |
| 토큰도 쿠키도 없음, `Authorization`이 Bearer 모양이 아니거나 2개 이상, 검증 실패 (만료, 서명 등 3절의 규칙) | 401 `1001` |
| 유효한 auth 토큰, 게이트웨이 토큰 | 403 `1002` |
| `Authorization` 없이 `test_token`, `jwt_token`, 웹 세션 쿠키만 있음 (유효한지는 보지 않음) | 403 `1002` |
| `Origin`이 `gateway.cors.allowed-origins`에 없음 (인증보다 먼저) | 403 (본문 없음) |

- 통과하면 토큰의 로그인 아이디가 등록자와 수정자로 저장됩니다. 요청 헤더 `employee_number`는 보지 않습니다.
- 지금은 유효한 common 토큰이 있으면 누구나 부를 수 있습니다. 관리자 역할(유형 `01`) 확인은 미구현입니다 (P4-9, ADR-010) → 그 전에는 켜지 않습니다. `DevRouteConfigTest`가 `dev` 설정에 켜져 있으면 실패합니다.

## 7. 서명 키

- 키 설정 = [configuration.md](configuration.md) 2-3절. common 키가 64바이트 미만, auth 키가 32바이트 미만, 게이트웨이 키가 48바이트 미만이거나, 키·`jwt.auth.issuer`가 없으면 게이트웨이가 기동하지 않습니다.
- `jwt.web-session.secret`이 없거나 비어도 기동하지 않습니다. 화면의 `NEXTAUTH_SECRET`과 같은 값이어야 하고, 바꿀 때 화면과 함께 바꿉니다.
- common, auth 키를 바꿀 때는 common·auth·게이트웨이를 함께 바꿉니다 ([runbook.md](runbook.md) 5절). `jwt.gateway.secret`은 게이트웨이만 쓰므로 혼자 바꿀 수 있습니다.

## 8. 확인 상태

| 항목 | 상태 |
|---|---|
| 위 1~4절 동작 | 로컬 테스트로 확인 (`CommonJwtAuthenticationTest`·`AuthJwtAuthenticationTest`·`AuthenticationDomainServiceTest`·`JwtConfigTest`) |
| 실제 common 로그인 토큰 통과 | 내 PC에서 dev 설정으로 확인 (P3-1). 개발 서버에서는 SDK 로그인 과정의 common 토큰 확인이 통과함 (2026-12-24). common 토큰을 직접 붙여 라우트를 부르는 것은 서버 미확인 |
| 게이트웨이 토큰 발행과 검증 | 로컬 테스트로 확인 (`UserLoginTest`, `GatewayTokenDomainServiceTest`, `GatewayJwtAuthenticationTest`, `ServiceRouteTest`). 개발 서버에서 실제 common으로 로그인해 조회와 주문 1건이 전달됨 (2026-12-24) |
| 로그인 이력의 IP | 개발 서버에서 저장됨. 실제 PC의 IP와는 다름 (노드 주소로 추정) |
| 웹 세션 쿠키 확인, 화면 주소 확인, 웹소켓 | 로컬 테스트로 확인 (`SessionCookieAuthenticationTest`, `CorsTest`, `WebSocketRouteTest`). NextAuth 4.24.14가 만든 쿠키도 해독함 (`JwtConfigTest`). 개발 서버의 실제 쿠키와 브라우저는 서버 미확인 |
| 관리 API 인증 (6절) | 로컬 테스트로 확인 (`AdminAuthenticationTest`, `ApiControllerTest`, `UserLoginDisabledTest`). 개발 서버에서는 켜지 않아 서버 미확인 |
| 실제 auth(SSO) 토큰 검증 | 서버 미확인 (로그인 아이디 조회 P3-3 뒤 확인) |
| 운영 키·클레임이 개발과 같은지 | 모름 |

## 9. 관련 코드

| 역할 | 클래스 (`commandservice` 아래) |
|---|---|
| 필터 (자격 증명 고르기·헤더 교체) | `infrastructure/adapter/gateway/JwtAuthenticationFilter` |
| 관리 API 인증 | `infrastructure/adapter/gateway/AdminAuthenticationFilter` |
| 웹 세션 쿠키 고르기와 조각 잇기 | `infrastructure/adapter/gateway/WebSessionCookieResolver` |
| `JwtParser` 설정 (발급처별 키·알고리즘 고정·zip 거절·auth와 게이트웨이 `iss`), 게이트웨이 서명 키 | `infrastructure/config/JwtConfig` |
| 발급처 분기·Bearer `alg` 판별·클레임 검사 | `domain/service/AuthenticationDomainService` |
| 자격 증명 출처 | `domain/code/Code`의 `TOKEN_SOURCE_…` |
| 인증 실패 사유 | `domain/code/Code`의 `AUTHENTICATION_FAILURE_…` |
| SDK 로그인 | `infrastructure/adapter/web/UserController` → `application/service/UserService` → `domain/service/UserDomainService` |
| common 로그인 호출 | `infrastructure/adapter/proxy/CommonClientImpl` |
| 게이트웨이 토큰 서명 | `domain/service/GatewayTokenDomainService` |
| 검증 진입점 | `application/ports/in/AuthenticationUseCase` → `application/service/AuthenticationService` |
