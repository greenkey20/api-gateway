# 인증과 신원 헤더

- 게이트웨이가 하위 서비스로 넘기는 요청을 어떻게 인증하고 신원 헤더를 어떻게 바꾸는지 적습니다.
- 설계 배경 = [architecture.md](architecture.md), 키 설정 = [configuration.md](configuration.md) 2-3절, 오류 코드 = [api.md](api.md).
- 상태: common 발급처 구현됨 (P3-1). auth 발급처·사용자 조회는 미구현 (P3-2 이후). 관리 API(`/admin`·`/api`) 인가는 별도 작업 (ADR-010).

## 1. 발급처

| 발급처 | 전달 방법 | 서명 | 클레임 | 상태 |
|---|---|---|---|---|
| common | `Authorization: Bearer <토큰>` 또는 쿠키 `test_token` | HS512 | `sub`(사번)·`userId`(사용자 ID 문자열)·`roles`·`iat`·`exp`, `iss` 없음 | 구현됨 |
| auth | 쿠키 `jwt_token` | HS256 | `sub`(= common `userId`)·`iss`·`iat`·`exp`, 사번·역할 없음 | 미구현 (P3-2). 지금은 `jwt_token`만 오면 401 |

- 두 발급처의 토큰 헤더 `kid`가 같아 kid로 발급처를 구분할 수 없습니다. 게이트웨이는 쿠키 이름·서명 알고리즘·`iss` 유무로 구분합니다.
- 개발 서버에서는 두 발급처의 서명 키가 같습니다 (관찰). 그래서 common 검증은 HS512만 받고 `iss`가 있는 토큰을 거절합니다 → auth 토큰이 common 토큰으로 통과하지 않습니다. 운영 키가 같은지는 모르므로 설정 키를 발급처별로 나눕니다.

## 2. 적용 범위

- 게이트웨이 라우트로 하위 서비스에 넘기는 모든 요청에 적용합니다 (전역 필터 `JwtAuthenticationFilter`, ADR-028). 인증을 건너뛰는 라우트는 없습니다.
- 예약 경로(`/admin`·`/api`·`/metrics`)는 예약 경로 필터가 먼저 404로 막으므로 이 필터까지 오지 않습니다.
- 게이트웨이 자신의 지표·헬스(`/metrics/...`)와 관리 API는 라우트를 거치지 않아 대상이 아닙니다.

## 3. 처리 순서

1. 자격 증명 고르기 (ADR-011)

   | 들어온 것 | 결과 |
   |---|---|
   | `Authorization` 헤더 1개, `Bearer ` + 값 | 그 토큰으로 검증 (쿠키는 보지 않음) |
   | `Authorization`이 Bearer 형식이 아님 (`Basic`·소문자 `bearer`·`Bearer ` 뒤가 빈 값 등) | 401, 쿠키로 내려가지 않음 |
   | `Authorization` 헤더 2개 이상 | 401 |
   | `Authorization` 없음, `test_token` 쿠키 1개 | 그 토큰으로 검증 (값이 따옴표로 감싸져 있으면 따옴표를 뺀 값) |
   | `Authorization` 없음, `test_token`과 `jwt_token`이 함께 | 401 |
   | `Authorization` 없음, `jwt_token`만 | 401 (auth 검증은 P3-2) |
   | 같은 이름 쿠키(`test_token`)가 2개 이상 | 401 |
   | 아무것도 없음 | 401 |

2. 토큰 검증

   | 검사 | 실패하면 |
   |---|---|
   | 서명 (HS512, 키 = `jwt.common.secret`) | 401 |
   | 헤더 `alg`가 정확히 `HS512` (`none`·HS256·RS256 등은 서명이 맞아도 거절) | 401 |
   | 헤더 `zip`(압축) 없음 | 401 |
   | `exp` 있음, 지나지 않음 (시각 오차 허용 0) | 401 |
   | `iss` 없음 | 401 |
   | `sub` = 비어 있지 않은 문자열, 제어 문자 없음 | 401 |
   | `userId` = 숫자만 든 문자열, long 범위, 0보다 큼 | 401 |

3. 하위로 보낼 요청 고치기

   | 헤더 | 처리 |
   |---|---|
   | `user_id` | 들어온 값(대소문자 변형·중복 포함)을 모두 지우고 `userId` 1개로 채움. 숫자로 읽은 값을 다시 문자열로 씀 (`007` → `7`) |
   | `employee_number` | 들어온 값을 모두 지우고 `sub` 1개로 채움 |
   | `entity_id`·`portfolio_id` | 그대로 전달 (화면이 바꾸는 작업 대상 값) |
   | `Authorization` | 지움 |
   | `Cookie` | 프레임워크가 읽어 낸 쿠키 목록(토큰을 고를 때와 같은 기준)에서 `test_token`·`jwt_token`만 빼고 나머지로 다시 만듦 (한 줄, 이름이 다른 쿠키끼리 순서는 유지하지 않음, 형식이 잘못돼 읽히지 않은 조각은 보내지 않음, 따옴표로 감싼 값은 따옴표가 빠진 채 감 (`keep="x"` → `keep=x`)). 남는 쿠키가 없으면 헤더를 지움 |

- API 권한은 업무 데이터 소유 확인을 대신하지 않습니다. 조직·포트폴리오 권한 확인은 하위 서비스 책임입니다.

## 4. 실패 응답

- 모든 인증 실패는 HTTP 401, `{"status":"error","content":{"errorCode":"1001","errorMessage":"인증에 실패했습니다.","extraMessage":"인증에 실패했습니다."}}` 하나입니다. 실패 사유(만료·서명 불일치 등)는 응답에 넣지 않습니다.
- 하위 서비스는 호출하지 않습니다.
- 로그: 전역 예외 처리기가 WARN 한 줄(메서드·경로·코드)만 남깁니다. 토큰·쿠키·클레임은 남기지 않습니다. 서버는 `LOG_LEVEL=ERROR`라 이 줄이 보이지 않으며, 실패 사유는 접근 로그(P3-5)에 남길 예정입니다.

## 5. 서명 키

- 키 설정 = [configuration.md](configuration.md) 2-3절. 키가 없거나 64바이트 미만이면 게이트웨이가 기동하지 않습니다.
- 키를 바꿀 때는 common·auth·게이트웨이를 함께 바꿉니다 ([runbook.md](runbook.md) 5절).

## 6. 확인 상태

| 항목 | 상태 |
|---|---|
| 위 1~4절 동작 | 로컬 테스트로 확인 (`CommonJwtAuthenticationTest`·`AuthenticationDomainServiceTest`·`JwtConfigTest`) |
| 실제 common 로그인 토큰 통과 | 서버 미확인 (개발 서버 배포 뒤 정상 토큰으로 확인) |
| 운영 키·클레임이 개발과 같은지 | 모름 |

## 7. 관련 코드

| 역할 | 클래스 (`commandservice` 아래) |
|---|---|
| 필터 (자격 증명 고르기·헤더 교체) | `infrastructure/adapter/gateway/JwtAuthenticationFilter` |
| 검증기 설정 (키·HS512 고정·zip 거절) | `infrastructure/config/JwtConfig` |
| 클레임 검사 | `domain/service/AuthenticationDomainService` |
| 진입점 | `application/ports/in/AuthenticationUseCase` → `application/service/AuthenticationService` |
