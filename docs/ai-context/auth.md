# 인증·권한

- 대상: `common`·`auth`·`common_query`·`tradegene-web`(읽기만)
- 비밀 값·issuer 상수·SSO 연계 주소는 적지 않음
- 경로 약어: `common/…` = `common/src/main/java/com/tradegene/common/commandservice/…`, `auth/…`도 같은 방식

## 1. 흐름

### 1.1 일반 로그인 — 화면 (VERIFIED-SRC)

- `tradegene-web/src/pages/api/auth/[...nextauth].page.ts` credentials `authorize`
  - 접속 호스트가 KDB면 `API.authLoginUser` (auth `/api/user/login`), 아니면 `API.loginUser` (common `/api/user/login`) → 우리은행 = common
  - 이어서 `API.getUserAllDetail` (common-query `/api/user/detail-all`) 호출
  - 세션에 `user_id`·`username`(사번)·역할을 둠, `access_token: undefined` → JWT를 세션에 두지 않음
  - 세션 `maxAge` 10시간 (151행)
- 업무 요청 신원 = 화면이 세션 값으로 보내는 헤더 (`src/hooks/use-api-headers.ts` 15~18, Bearer 줄은 주석 12행)
  - `user_id` = `session.user_id`, `portfolio_id` = `session.portfolio_id`, `entity_id` = `session.organization_id`, `employee_number` = `session.username`
  - 화면은 `trace_id`를 보내지 않음 → 첫 MSA의 `WebInterceptor`가 생성

### 1.2 common 발급 (VERIFIED-SRC)

| 단계 | 위치 | 동작 |
|---|---|---|
| 입구 | `common/…/infrastructure/adapter/web/UserController.java` 169 `login` | `POST /api/user/login` |
| 검증 | `common/…/domain/service/UserDomainService.java` 1169 `_checkLoginValid1`, 1219 `_checkLoginValid2` | 사용자 없음, `valid_yn` N (90일 미사용 비활성 / 사용정지 문구 구분), 비밀번호 오류 5회 이상(LDAP 아닐 때), 비밀번호 불일치 → `DomainException(ERROR_0002)` |
| 실패 기록 | 같은 파일 721~732 | LDAP 아닐 때 실패 횟수 저장 후 다시 던짐 |
| 클레임 | 같은 파일 750~753 | `roles` = roleId 문자열 1개, `userId` 문자열, subject = `user_defined_field` |
| 서명 | `common/…/infrastructure/security/JwtProvider.java` 23~38 `generateToken` | 키 = `jwt.secret` UTF-8 바이트, `signWith(key)`, 유효시간 코드 상수 1시간 (17행), 헤더 `kid` 고정 문자열 |
| 전달 | `UserController.java` 582~591 `_setJwtCookie` | 쿠키 `test_token` |

- VERIFIED-SRC 응답 본문에는 토큰 없음 (쿠키로만)
- 서명 알고리즘 HS512: VERIFIED-SRC (`signWith(key)`, 64바이트 키면 jjwt가 HS512 선택 — 라이브러리 동작은 INFERRED) + REPORTED (12/11 사용자가 업무 PC PowerShell로 실제 토큰 헤더 확인)
- VERIFIED-SRC 입력 `ldap_login_yn`이 Y면 LDAP 호출이 주석 처리돼 있어 인증 결과가 늘 false → `"LDAP 인증 실패"`로 거부 (709~711, 1232~1233)
- VERIFIED-SRC 중복 로그인 검사(다른 IP 로그인 거부)는 주석 처리됨 (1196~1201 무렵)

### 1.3 auth 발급 (VERIFIED-SRC)

- 일반 로그인: `auth/…/infrastructure/adapter/web/UserController.java` 25 `login` → `auth/…/domain/service/UserDomainService.java` 42 `login`
  - 사번 + `cancel_yn` N으로 `users` 조회 (54행), `passwordEncoder.matches` (387행)
  - `jwtProvider.generateToken(userId)` (103행)
- SSO
  - `WooriSSOController` `POST /api/sso/login`(41) → 외부 SSO → `GET /api/sso/woori/complete`(67) → `userUseCase.wooriSsoLogin`(96) → `UserDomainService.ssoLogin`(115~170, 토큰 165행) → 쿠키 → redirect
  - `SSOController` `POST /api/sso/agentProc`(92) → `ssoLogin` → 쿠키(108)
- 서명: `auth/…/infrastructure/security/JwtProvider.java` 33~45
  - subject = userId, issuer = 코드 고정 상수(20·41), `SignatureAlgorithm.HS256` 명시(42), 유효시간 = `jwt.access-exp-ms`(24)
- VERIFIED-SRC `auth/…/util/JwtUtil.java`는 `roles` 클레임을 넣는 별도 구현이나 호출처 없음

### 1.4 검증 (VERIFIED-SRC)

- auth
  - `auth/…/infrastructure/config/JwtAuthenticationFilter.java` 37~64
  - 쿠키 `jwt_token` → `JwtProvider.validateToken`(60) → `getClaims`(48~57): 서명·`exp`·`requireIssuer`
  - 성공하면 `request.setAttribute("userId")`(54)
  - 소비처 = `UserController.isLogin`(117) → `UserDomainService.isLogin`(175~)
    - 토큰 없음·무효 → `userId` 속성 없음 → `_checkIsLoginInput`이 `ERROR_0001 "SSO 로그인 실패"` (281~285)
    - 토큰 유효 → `cancel_yn` N·`valid_yn` Y로 사용자 조회(185) → `_setIsLoginOutput`(527)
    - UNCONFIRMED 조회 결과가 없을 때(`null` 복사)의 응답
  - 토큰 무효는 `validateToken`이 예외를 잡아 false 반환(60~67) → 필터의 `JwtException` → 401 경로(60)는 사실상 도달하지 않음
  - 화면은 `src/pages/sign-in/index.page.tsx` 44~47에서 `is-login` → `signIn("sso")`
- common
  - `common/…/infrastructure/config/JwtAuthenticationFilter.java` 34~84
  - `Authorization: Bearer` 먼저, 없으면 쿠키 `test_token`
  - 검증은 `extractAllClaims`(103~122), 성공하면 `request.setAttribute("username")`(76)
  - `common/…/security/JwtProvider.validateToken`·`getUsername`은 호출처 없음
  - VERIFIED-SRC (2026-12-22 P3-1 조사) 필터의 검증 키 출처·키 바이트 해석·issuer 확인이 발급 쪽(`JwtProvider` 23~25: 설정 `jwt.secret`의 UTF-8 바이트, 알고리즘 지정 없이 `signWith(key)`)과 다름 (필터 30·31·59·139~143줄). 값은 기록하지 않음
  - INFERRED 위 차이로 필터가 발급 토큰을 거절할 수 있음 → 게이트웨이는 common 필터의 검증 결과에 기대지 않고, 하위로 보낼 때 `Authorization`·`test_token`을 지움 (open-questions Q4, ADR-011)
  - 게이트웨이 구현 = `guide/authentication.md` (jjwt 0.11.5 같은 버전, 키 = 설정 문자열 UTF-8 바이트로 발급과 같게, ADR-027)
- 인가
  - 두 모듈 `SecurityConfig`(common 36~67)·`SecurityWebConfig`(auth 30~53) 모두 `permitAll("/**")` → 뒤의 `anyRequest().authenticated()`는 사실상 적용 안 됨
  - SecurityContext 미설정 → Spring Security가 막는 API 없음

### 1.5 사용자 조회 `detail-all` (VERIFIED-SRC)

- `common_query/…/queryservice/infrastructure/adapter/web/UserController.java` 57
- → `application/service/UserService.java` 52~59 (`@Transactional(readOnly = true)`)
- → `domain/service/UserDomainService.java` 91~115
- 조회 순서: users → role (사용자당 1개) → `portfolioQueryClient.detailUserUse()` (Feign 동기) → 포트폴리오가 있으면 조직
- 요청: `GET /api/user/detail-all?user_id=<숫자>` (`UserDetailAllRequest`, `@QueryString`). `user_id` 없음·0 → `ERROR_0001 "사용자ID"` (`_checkDetailAllInput` 221~228)
- 응답: `ApiResponse.success(UserDetailAllResponse)` 단일 객체, 칸은 snake_case (`infrastructure/adapter/dto/UserDetailAllResponse.java` 9~73)
  - 사용자: `user_id`·`cancel_yn`·`valid_yn`·`user_defined_field`(사번)·`user_name`·`role_id`·`login_attempt_count`·`last_login_datetime` 등. 비밀번호 칸 없음
  - 역할: `role_type_code`·`role_identification`·`menu_user_group_name`·`access_pattern_type_code` 등
  - 조직·포트폴리오: `entity_id`·`entity_name`·`portfolio_id`·`portfolio_name`·`order_available_yn` (사용자가 쓰는 포트폴리오 1개 기준)
  - 그 밖: 트레이더·지점·딜러·계좌 번호 칸 (게이트웨이에 필요 없음)
- **사용자 유효성 거르지 않음**: `userReader.findByUserId`(`UserReaderImpl` 15~16 = `findById(...).orElse(null)`)는 `cancel_yn`·`valid_yn` 조건이 없음 → 취소·비활성 사용자도 응답함. 게이트웨이가 응답의 `cancel_yn` N·`valid_yn` Y를 직접 확인해야 함
- 실패 동작 (VERIFIED-SRC 코드 경로, 실제 응답은 실행 확인 안 함 → INFERRED)
  - 없는 `user_id` → `user`가 null → `user.getRoleId()`에서 NPE → starter `RestErrorHandler` `Exception` 처리 → 500 `ERROR_9999`
  - 역할 없음 → `RoleReaderImpl.findByRoleId`가 null → `MapperUtil.copyProperties(null, …)` 동작 UNCONFIRMED
  - 포트폴리오 조회 실패 → Feign 오류가 `FeignErrorDecoder`로 예외 → 전체 실패. 응답 `content`가 null이면 `_setDetailAllOutput` 156행 `portfolioDetailResponse.getPortfolioId()`에서 NPE → 500
  - Feign 타임아웃 설정 키 없음 (`common_query` dev 설정) → Feign 기본값 사용 (INFERRED)
- 게이트웨이 영향 [제안]: 500·시간 초과는 모두 거절(fail closed), "사용자 없음"과 "시스템 오류"를 응답으로 구분할 수 없음 → 게이트웨이 오류 코드는 하나로 묶고 로그에만 구분

### 1.6 역할·메뉴 권한 표와 `access_pattern_type_code` (VERIFIED-SRC, 2026-12-14)

- 표 구조 (`0.etc/database/0.1/3.create-table-index.sql`)
  - `trg.roles` 1911~1929: `role_identification varchar(10)`(ix01)·`menu_user_group_name`·`access_pattern_type_code varchar(2)`·`role_type_code varchar(2)`
  - `trg.users` 2071~: `role_id bigint` → 사용자당 역할 1개 (JWT `roles` = roleId 1개와 일치)
  - `trg.menu_authorities` 2827~2842: `menu_id`·`role_id`·`access_pattern_type_code` = 메뉴↔역할 N:N 연결 표, `menu_authorities_ix01 (role_id)`. FK·UNIQUE 없음
  - `trg.menus` 2844~: `menu_identification varchar(10)`(ix01)·`menu_name varchar(200)`·`high_menu_id`·`menu_sequence`·`menu_url varchar(255)`
- `access_pattern_type_code` 코드값: `01` 조회 / `02` 조회·저장
  - `common/…/commandservice/domain/code/Code.java` 54~56 (`ACCESS_PATTERN_TYPE_R`·`ACCESS_PATTERN_TYPE_CRUD`). `bond_order`·`algorithm_simulator_bond_order`·`derivative_order`·`legacy_interface` `Code.java`에 같은 정의 복사
  - 화면: `tradegene-web` 브랜치 `src/shared/codes.ts` 2782~2796 (`01` 조회, `02` 저장)
- 저장
  - `roles`: 역할 등록·수정 입력값 그대로, 비면 거절 (`common/…/domain/service/RoleDomainService.java` 254·286·303·325)
  - `menu_authorities`: 등록 시 항상 `02` 고정 (`MenuAuthorityDomainService.java` 115, `MenuDomainService.java` 176) → 메뉴 단위 구분은 실제로 쓰이지 않음
- 사용
  - common-query 역할별 메뉴 조회가 `ma.access_pattern_type_code`를 응답에 포함 (`common_query/…/adapter/database/MenuAuthorityQueryReaderImpl.java` 49, `adapter/web/MenuAuthorityController.java` 103·138) → 화면이 받음 (`menu-authority-management/_components/page-content/index.tsx` 29). 화면에서 버튼 제어에 쓰는지는 UNCONFIRMED
  - 서버 측 검사 없음: 유일한 검사 `kill_switch_order/…/KillSwitchOrderService.java` 309~311은 주석 처리. 바로 위 실제 수행 권한 검사는 `role_type_code` (`04` 마스터딜러)
- `role_type_code`: `01` 시스템사용자·`02` 딜러·`03` 조회사용자·`04` 마스터딜러 (VERIFIED-SRC 2026-12-14 `common/…/domain/code/Code.java` 69~73 `ROLE_TYPE_ADMIN` 등. 같은 정의가 `bond_order/…/Code.java` 109~113에도 있음)
  - `01`은 사실상 IT관리자: 새 메뉴는 첫 `01` 역할에 자동 권한, `01` 역할 메뉴 권한 변경 불가 (`MenuDomainService.java` 48, `MenuAuthorityDomainService.java` 134~136) → 게이트웨이 관리 API 인가 기준 (ADR-010)
- 초기 데이터 DML (`0.etc/database/0.1/5.initial-data…sql` 6~9, `6.initial-data…sql` 177~180, 모두 주석 처리 상태)
  - `access_pattern_type_code`: ROLE000001 IT관리자·000002 거래원·000003 마스터거래원 = `02`(저장), ROLE000004 백오피스담당자 = `01`(조회)
  - `role_type_code`: ROLE000001 IT관리자 = `01`, 000002 거래원 = `02`, 000003 마스터거래원 = `04`, 000004 백오피스담당자 = `03` (VERIFIED-SRC 2026-12-14 재확인. 이전 기록은 이 줄에 `access_pattern_type_code` 값을 역할 유형처럼 적었음 → 정정)
  - `menu_authorities`는 ROLE000001에 전체 메뉴 `02`. 현재 개발 DB 값은 조회 안 함
- 게이트웨이 영향 [제안]: API 권한 표(`tagw.api_authorities`)는 `menu_authorities` 구조(api_id·role_id N:N)를 따르되 `access_pattern_type_code`는 두지 않음 → API 단위로 등록한 서비스는 `apis` 행이 메서드+경로라 연결 자체로 조회/저장 구분. 서비스 단위 행은 구분하지 않음 (ADR-036). 역할 단위 조회 전용이 필요해지면 `trg.roles.access_pattern_type_code`를 읽는 방식이 기존 의미와 맞음 (1/8 이후 후보)

### 1.7 `tradegene-desktop/web`의 로그인과 세션 쿠키 (VERIFIED-SRC, 2026-12-23)

- 로그인을 부르는 쪽은 브라우저가 아니라 Next 서버. `src/pages/api/auth/[...nextauth].page.ts` 52~53행

  ```ts
  ? await API.authLoginUser(loginRequest, request)
  : await API.loginUser(loginRequest, request);
  ```

  - common = 사번, 비밀번호 로그인. auth = KDB 로그인과 SSO 로그인
- 비밀번호 5회 잠금은 common에 있음. `UserDomainService.java` 1191~1194행

  ```java
  int maxLoginAttemptCount = 5;

  if (input.getLdapLoginYn().equals(Code.NO) && user.getLoginAttemptCount() >= maxLoginAttemptCount) {
  ```

  - `ldap_login_yn`이 없으면 이 줄에서 오류가 남 → 게이트웨이는 `N`을 보냄 (ADR-033)
- 세션 쿠키 (next-auth 4.24.14, 라이브러리 배포본에서 확인)

  | 항목 | 값 |
  |---|---|
  | 이름 | 웹 주소가 http면 `next-auth.session-token`, https면 `__Secure-next-auth.session-token` |
  | 종류 | JWE. `alg` = `dir`, `enc` = `A256GCM` |
  | 키 | `NEXTAUTH_SECRET`에서 HKDF(SHA-256, salt 빈 값, info `NextAuth.js Generated Encryption Key`)로 만든 32바이트 |
  | 만료 확인 | 시각 차이 15초까지 허용 |
  | 나뉜 쿠키 | 3,933자를 넘으면 이름 뒤에 `.0`, `.1`을 붙여 나눔. 라이브러리는 번호순으로 이어 붙이고, 빠진 번호가 있는지는 확인하지 않음 |
  | 담긴 값 | `user_id`(사용자 번호), `username`(사번), `organization_id`, `session_id`, `user_all_detail` 등 |
  | 유효 시간 | 10시간(151행). 세션을 조회할 때마다 다시 발급되어 만료가 뒤로 밀림. 쿠키 안의 `exp`는 로그인 직후에는 30일 뒤, 다시 발급된 뒤에는 10시간 뒤 (VERIFIED-RUN 2026-12-24, ADR-035) |

  - `encode`, `decode`, `cookies`, `secret`을 따로 설정하지 않음 → 라이브러리 기본값
  - 세션 하나만 유효하게 하는 `validateSession` 호출은 주석 처리됨 (157행)
- NextAuth 4.24.14가 테스트용 키로 만든 쿠키는 Java로 풀림 (VERIFIED-RUN 2026-12-24, ADR-035 6절)
- UNCONFIRMED 개발 서버에서 실제로 로그인한 쿠키를 풀 수 있는지, 몇 개로 나뉘는지 → P3-7

## 2. 토큰 명세 비교 (VERIFIED-SRC; 알고리즘·클레임·유효시간·`kid`는 REPORTED 12/11 사용자 확인과도 일치)

| 항목 | common 토큰 | auth 토큰 |
|---|---|---|
| 발급 API | common `POST /api/user/login` | auth `POST /api/user/login`, `/api/sso/agentProc`, `/api/sso/woori/complete` |
| `iss` | 없음 | 코드 고정 상수 (`jwt.issuer` 설정은 어떤 코드도 읽지 않고 값도 상수와 다름). 상수는 `JwtProvider` 20행과 `util/JwtUtil` 20행 두 곳, 값이 같음 (VERIFIED-SRC 2026-12-23 P3-2, 값 비교만) |
| 알고리즘 | HS512 (키 길이로 선택) | HS256 (명시) |
| 서명 키 출처 | `jwt.secret` | `jwt.secret` (dev·test·prod 설정 파일 값이 common과 같음, VERIFIED-SRC 2026-12-23 P3-2 해시 비교, 값은 기록 안 함. 운영 서버 실제 값은 모름) |
| `kid` | 고정 문자열 | 같은 고정 문자열 |
| `sub` | 사번 (`user_defined_field`) | `userId` |
| 사용자 ID | `userId` 클레임 (문자열) | `sub` |
| 사번 | `sub` | 없음 |
| 역할 | `roles` = roleId 문자열 1개 | 없음 |
| 만료 | 1시간 코드 상수 (`jwt.access-exp-ms` 미사용) | `jwt.access-exp-ms` |
| 쿠키 | `test_token`: HttpOnly·Secure·SameSite=None·Path `/`·Max-Age 1일 | `jwt_token`: HttpOnly·Secure 없음·SameSite=Lax·Path `/`·Max-Age 1일 |
| 요청에서 추출 | Bearer 먼저, 다음 쿠키 | 쿠키만 |
| 토큰 없음 | 통과 | 통과 |
| 검증 실패 | 401 + `ErrorDto` 단독 (`ApiResponse` 없음, 오류 코드는 `ERROR_9999` = 본래 500용, 124~137) | 통과 → `is-login`이 `ERROR_0001` |

## 3. 모듈 간 차이 요약

- 같은 설정 키(`jwt.secret`)를 쓰지만 알고리즘·클레임·추출 방식·실패 처리가 모두 다름
- 실패 응답 형식이 starter `RestErrorHandler`(`ApiResponse` 있음)와 다름
- 두 발급처 모두 인가를 강제하지 않음

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| 쿠키 이름·클레임 구조 | REUSE | 실제 발급 토큰 형식 |
| 발급처 판별: `iss` 유무 + 알고리즘 | ADAPT [제안] | `kid`가 같아 구분 불가 |
| 사용자 유효성 기준 `cancel_yn` N·`valid_yn` Y | REUSE | auth `isLogin` 185행. `detail-all`은 거르지 않으므로 게이트웨이가 응답 칸으로 확인 |
| `detail-all`로 사번·역할 보강 | ADAPT [제안] | Feign 동기 연쇄 → 캐시·타임아웃·실패 시 거절 |
| 기존 JWT 필터 구현 | AVOID | 서블릿 전용, 실패 처리 불일치 |
| `JwtUtil` | AVOID | 미사용 |
| 하위 전달 때 토큰 제거 (`Authorization`·두 쿠키) | [제안] | 하위 서비스는 JWT를 쓰지 않음, common 필터 영향 회피 |
| 관리 화면 로그인 = common 로그인 API 서버 호출 → `Set-Cookie`의 `test_token` 검증 → 자체 쿠키 | [제안] | common 로그인 응답 본문에 토큰 없음 |
