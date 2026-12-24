# ADR-033 게이트웨이 토큰 — SDK 로그인 때 게이트웨이가 10시간 토큰을 발행

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-23 |
| 결정자 | 사용자 |
| 관련 | P3-6, P6-4, L-2, L-4, ADR-026 (기각), ADR-010, ADR-011, ADR-024, ADR-027, ADR-029, ADR-030, ADR-032, ADR-034 |

## 1. 배경 (Context)

- Python SDK는 common이나 auth를 직접 부르지 않고 게이트웨이에서 토큰을 받기로 함
- common 토큰은 1시간 유효함. 몇 시간 동안 도는 매매 프로그램이 중간에 멈출 수 있음
- common 로그인 응답 본문에는 토큰이 없고 `test_token` 쿠키로만 줌 (`docs/ai-context/auth.md` 1.2절)

## 2. 결정 요인 (Decision Drivers)

- 업무 연속성: 토큰 만료로 매매 프로그램이 멈추지 않아야 함
- 단순함: 토큰을 다시 받는 코드를 SDK와 각 서비스에 되풀이해 넣지 않음
- 보안: 발급처가 다른 토큰이 서로 통과하지 않아야 함. 확인할 수 없으면 거절함
- 기존 시스템 호환성: 기존 MSA를 고치지 않음

## 3. 대안 (Alternatives)

### A. common 토큰을 그대로 전달 (ADR-026)

- 장점: 게이트웨이가 토큰을 만들지 않음
- 단점: 1시간마다 다시 로그인해야 함. SDK가 쿠키에서 토큰을 꺼내야 함

### B. 게이트웨이가 토큰을 발행 (선택)

- 장점: 유효 시간을 게이트웨이가 정함. SDK는 응답 본문에서 토큰을 읽음
- 단점: 게이트웨이가 지킬 키가 하나 늘어남. 발행한 토큰은 만료될 때까지 통과함

### C. API 키 또는 클라이언트 인증서(mTLS)

- 장점: 프로그램이 사용자 비밀번호를 다루지 않음
- 단점: 발급, 폐기, 갱신 절차를 새로 만들어야 함 → 운영 적용 때 다시 검토 (L-4)

## 4. 결정 (Decision)

B 채택

```
SDK        → 게이트웨이  POST /api/user/login {user_defined_field, password}
게이트웨이 → common      POST /api/user/login
common     → 게이트웨이  common 토큰 (1시간)        ← 게이트웨이가 확인만 하고 버림
게이트웨이 → SDK         게이트웨이 토큰 (10시간)   ← 새로 만들어 응답 본문에 담음
SDK        → 게이트웨이  API 호출 + Authorization: Bearer <게이트웨이 토큰>
```

- 사용자 번호와 사번을 얻는 곳: common 토큰 안의 `userId`와 `sub`. common이 DB에서 읽은 값으로 만듦

  ```java
  // common UserDomainService
  claims.put("userId", user.getUserId().toString());
  String token = jwtProvider.generateToken(user.getUserDefinedField(), claims);   // sub = 사번
  ```

  - 기존 common 토큰 확인 코드(P3-1)로 서명, 만료, 값을 확인한 뒤에만 씀. 확인되지 않으면 게이트웨이 토큰을 발행하지 않음
- 토큰에 넣는 값

  | 이름 | 약자 풀이 | 넣는 값 |
  |---|---|---|
  | `iss` | Issuer, 발급자 | `api-gateway` |
  | `sub` | Subject, 토큰의 주인 | 사번 |
  | `userId` | common 토큰의 이름을 그대로 씀 | 사용자 번호 |
  | `jti` | JWT ID, 토큰 고유 번호 | 임의의 고유 값 |
  | `iat` | Issued At, 발급 시각 | 발급한 시각 |
  | `exp` | Expiration Time, 만료 시각 | 발급 10시간 뒤 |

- 서명: HS384, 전용 키 `jwt.gateway.secret` (환경별 설정 파일, ADR-029와 같은 방식)
  - common은 HS512, auth는 HS256이라 토큰 헤더의 `alg`로 확인 규칙을 고를 수 있음 (ADR-030에 한 갈래 추가)
- 확인: HS384만 허용, `iss`가 게이트웨이, `exp` 필수, 압축 토큰 거절. 하나라도 어긋나면 401 `1001`
- 유효 시간 10시간: 웹 세션(`maxAge` 10시간)과 같게 맞춤
- common 호출
  - `ldap_login_yn` = `N`을 보냄. 값이 없으면 common이 오류를 냄
  - 사용자 IP를 `HTTP_CLIENT_IP`로 전달. common이 이 헤더로 로그인 이력의 IP를 저장함 (기존 화면 `appAxios.ts`와 같음)
    - `X-Forwarded-For`는 쓰지 않음. 공통 라이브러리(`WebAutoConfiguration`)의 `ForwardedHeaderFilter`가 이 헤더를 감춰 common의 컨트롤러가 읽지 못함
    - 실제 접속 주소가 IPv4일 때만 보냄. 이력의 IP 칸이 15자라 IPv6은 들어가지 않음
    - 밖에서 보낸 `HTTP_CLIENT_IP`와 `X-Forwarded-For`는 꾸밀 수 있어 쓰지 않음. 쿠버네티스에서 Spring Boot는 `X-Forwarded-For`를 기본으로 믿으므로 `server.forward-headers-strategy=none`으로 끔
  - 자동으로 다시 부르지 않음. common은 비밀번호가 5회 틀리면 계정을 잠금
  - 연결 1초, 응답 본문을 다 받을 때까지 5초
- 응답: 본문에 `access_token`, `token_type`, `expires_in`, `user_id`. `Cache-Control: no-store`. 비밀번호와 토큰은 로그에 남기지 않음
- 로그인 API는 설정으로 켜고 끔
- 오류 응답

  | 상황 | 응답 |
  |---|---|
  | 사번 또는 비밀번호 누락 | 400 `0001` |
  | common이 로그인을 거절함 (400 `0002`) | 401 `1001` |
  | common에 연결할 수 없음, common 오류, 토큰이 없거나 잘못됨 | 503 `1005` |
  | 정한 시간 안에 응답이 없음 | 504 `1006` |

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- SDK는 하루 업무 동안 한 번만 로그인하면 됨
- 기존 MSA 변경 없음

### 감수할 것 (Negative)

- 10시간 안에 계정을 정지하거나 비밀번호를 바꿔도 이미 준 토큰은 만료될 때까지 통과함
  - 급할 때 쓸 수 있는 방법은 `jwt.gateway.secret` 교체뿐이고, 이때 모든 사용자의 게이트웨이 토큰이 함께 무효가 됨

### 남은 위험 (Risks)

- 한 사람의 토큰만 막는 기능이 없음 → L-2에서 정함. 방법 후보는 취소한 토큰의 `jti`를 만료 시각까지 Redis에 두고 요청마다 확인하는 것
- 프로그램이 사용자 비밀번호를 저장하게 될 수 있음 → L-4

- NodePort를 지나면 접속 주소가 노드 주소로 바뀔 수 있음 → 로그인 이력에 실제 PC의 IP가 남는지 개발 서버에서 확인
- 관리 화면은 `forward-headers-strategy=framework`를 쓰기로 함(ADR-008) → 관리 화면을 만들 때(P4) 이 설정과 맞춰야 함

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR33-001 | 로그인 성공 | 응답 본문에 게이트웨이 토큰, `Cache-Control: no-store` | 확인됨(실행) (`UserLoginTest`) |
| ADR33-002 | 4절 오류 응답 표의 모든 상황 | 표와 같음, common 호출 1건 | 확인됨(실행) (`UserLoginTest`, `UserLoginConnectFailureTest`). 필수값 누락은 common 호출 0건, 연결 실패는 전달 0건 |
| ADR33-003 | common 토큰의 서명, 만료, 사번이 잘못됨 | 게이트웨이 토큰을 발행하지 않음 | 확인됨(실행) (`UserLoginTest`) |
| ADR33-004 | 게이트웨이 토큰이 만료, `exp` 없음, 다른 키, `iss` 없음이나 불일치, 알고리즘 변조 | 401 `1001` | 확인됨(실행) (`GatewayJwtAuthenticationTest`) |
| ADR33-005 | common, auth 토큰의 기존 테스트 | 그대로 통과 | 확인됨(실행) (`CommonJwtAuthenticationTest`, `AuthJwtAuthenticationTest` 파일 변경 없이 통과) |
| ADR33-006 | 로그인 요청 처리 뒤 로그 | 비밀번호와 토큰 없음 | 확인됨(실행) (`UserLoginTest`, DEBUG 로그) |
| ADR33-007 | 로그인 API를 설정으로 끔 | 404 | 확인됨(실행) (`UserLoginDisabledTest`) |
| ADR33-008 | 쿠버네티스 환경에서 `X-Forwarded-For`, `HTTP_CLIENT_IP`, `X-Forwarded-Prefix`를 꾸며 보냄 | common에 전달하는 IP와 경로 판정이 바뀌지 않음 | 확인됨(실행) (`ForwardedHeaderTest`) |
| ADR33-009 | 라우트로 `X-Forwarded-For`를 꾸며 보냄 / 접속 IP를 모름 | 하위로 가지 않음 / 헤더를 보내지 않음 | 확인됨(실행) (`ForwardedHeaderTest`) |
| ADR33-010 | 개발 서버에서 실제 계정으로 로그인 | 토큰을 받고 조회와 주문이 전달됨 | 확인됨(실행) (2026-12-24 개발 서버: 로그인, 서비스 28개 연결, 조회, 주문 1건. `X-Forwarded-For`로 보낸 접속 IP는 이력에 남지 않음 → `HTTP_CLIENT_IP`로 바꿈, 바꾼 뒤 이력에 IP가 저장됨. PC의 IP와는 다르고, 노드 주소로 추정함) |

## 7. 다시 검토할 조건

- 강제 로그아웃, 퇴사자 즉시 차단, 동시 접속 제한 중 하나라도 필요할 때 (L-2)
- 고객사 운영에 적용할 때 (외부 연동 인증 방식, L-4)

## 8. 참고 (References)

- `docs/ai-context/auth.md` 1.2절, 2절
- `docs/learning/jwt.md`
