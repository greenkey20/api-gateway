# ADR-010 관리 API 인가 기준과 자격 증명 — 역할 유형 `01`, 관리 화면 세션 또는 common Bearer

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-14 |
| 결정자 | 사용자 (architect 추천안 승인) |
| 보완 | 2026-12-15 사용자 결정 — 관리 경로 자격 증명 판정 순서(ADR-011보다 먼저), `Authorization` 형식 오류 거절, `detail-all` 응답 `user_id` 일치, `01` 전체 허용 유지·좁히기 보류 (교차 검토 `docs/reviews/ADR-010-013-review-codex-20261214.md` 지적 3·4·5). 상태·기존 결정 변경 없음. 2026-12-23 — SDK 로그인 `POST /api/user/login`은 관리 API가 아니므로 이 ADR의 허용 조건과 자격 증명 순서를 적용하지 않음 (ADR-033) |
| 관련 | 이슈 #5 (P1-4)·#19 (P4-5, REG-008), open-questions Q24·Q16, ADR-008 (예약 경로 `/admin`·`/api`), ADR-011, `docs/ai-context/auth.md`·`admin-ui.md` |

## 1. 배경 (Context)

- 게이트웨이 관리 API(`/api/**` register·modify·cancel·scroll)는 라우팅·API 권한·사용량 제한 정책을 바꿈 → 출입 규칙 자체를 바꾸는 경로
- ADR-008에서 예약 경로는 정했으나 누가 부를 수 있는지는 미결로 남김 (Q24)
- 노션 결정 기록(12/11): 관리 API는 common 관리 API와 같은 이름·형식, API 권한은 common 기존 역할 사용, 관리 화면은 자체 로그인(게이트웨이 경로 전용 쿠키), SSO 관리자는 1/8 이후
- 확인됨(소스)
  - common 역할 유형 코드 `01` 시스템사용자(`ROLE_TYPE_ADMIN`)·`02` 딜러·`03` 조회·`04` 마스터딜러 — `common/…/domain/code/Code.java:69-73`
  - `01`은 사실상 전체 메뉴를 가진 관리자: 새 메뉴는 첫 `01` 역할에 자동 권한, `01` 역할의 메뉴 권한은 변경 불가 — `MenuDomainService.java:48`, `MenuAuthorityDomainService.java:134-136`
  - common 역할·메뉴 관리 API는 서버 쪽 권한 검사가 없음 (`RoleController.java:25-82` 호출자 신원 미사용, `SecurityConfig.java:39-51` `permitAll("/**")`) → "common과 같은 기준"으로 옮길 서버 규칙이 없음
  - common JWT `roles` = roleId 문자열 1개 (`UserDomainService.java:750`). roleId는 DB identity 값 → 환경마다 다를 수 있음 (추론)
  - `detail-all` 응답에 `role_type_code`·`role_identification`·`cancel_yn`·`valid_yn` 있음 — `common_query/…/UserDetailAllResponse.java:13-27`
- 보고됨: 브라우저에 `test_token`·`jwt_token` 없음 (12/11 DevTools). 1/8 테스트 클라이언트는 토큰을 직접 받음

## 2. 결정 요인 (Decision Drivers)

- 보안: 관리 API는 신원 확인 성격 → 확인할 수 없으면 거절 (CLAUDE.md 3절). CSRF 표면 최소화 (와일드카드 CORS + credentials, Q16)
- 기존 시스템 호환성: common 역할 체계를 그대로 씀, 환경마다 다른 값(roleId)에 기대지 않음
- 운영: 역할 회수가 늦게 반영되지 않음, 복구 경로가 막히지 않음
- 일정: 사용자 조회(P3-3)를 재사용

## 3. 대안 (Alternatives)

### 허용 역할

#### A. 역할 유형 `01` + 호출마다 원천 확인 (선택)
- 장점: roleId에 기대지 않음, 기존 의미와 같음, 역할 회수·비활성이 다음 호출부터 반영
- 단점: `01` 역할 전부가 관리자 (세밀하지 않음), common-query 장애 = 관리 API 불가

#### B. 설정 목록 (허용 `role_identification`·roleId)
- 장점: 명시적·세밀
- 단점: 바꾸려면 재배포·helm 요청, roleId는 환경마다 다름, 목록이 비면 아무도 못 씀

#### C. 정책 표 자체 (관리 API도 역할-API 권한 표로 검사)
- 장점: 권한 모델 하나
- 단점: 첫 관리자 등록에 DML 필요, 스스로 권한을 지워 잠길 위험, 정책이 깨지면 고칠 수단도 막힘 (순환 의존)

### 자격 증명

#### X. 관리 화면 세션만
- 장점: 표면 최소 / 단점: 테스트 클라이언트·curl 자동화가 화면 로그인을 흉내내야 함

#### Y. 관리 화면 세션 + common Bearer (선택)
- 장점: 테스트 자동화 가능, Bearer는 다른 사이트가 실을 수 없어 CSRF 없음
- 단점: 검사 경로 둘 → 같은 인가 서비스로 묶어야 함

#### Z. 모든 업무 토큰 (common·auth, 쿠키 포함)
- 장점: 구현 단순
- 단점: SameSite=None `test_token` + 와일드카드 CORS로 CSRF 표면, SSO 관리자는 1/8 이후 결정과 충돌

## 4. 결정 (Decision)

- 허용 조건: `detail-all` 조회 결과 `role_type_code = '01'` 이고 `cancel_yn = 'N'`·`valid_yn = 'Y'`
  - `01` 전체 허용 = [유지 / 더 좁힐 때까지 보류] (2026-12-15 사용자 결정): 초기 개발 범위에서 유지, `01` 일부로 좁힐지는 보류. 최소 권한 위험은 5절, 재검토 조건은 7절
- 확인 시점: 관리 화면 로그인 때와 관리 API 호출 때 모두 같은 인가 서비스로 확인. 관리 API 호출 때는 캐시 없이 매번 `detail-all` 조회 (WebClient 비동기·타임아웃)
- 받는 자격 증명: 게이트웨이 관리 쿠키(관리 화면 로그인으로 발급) 또는 `Authorization: Bearer <common 토큰>`
  - auth 토큰(`jwt_token`)·`test_token` 쿠키로 관리 API 호출 → 거절
- 응답 매핑 (CLAUDE.md 7절 코드)
  - 자격 증명 없음·검증 실패 → 401 `1001`
  - 인증됐으나 허용 조건 불충족 (auth 토큰·`test_token` 쿠키 포함) → 403 `1002`
  - `detail-all` 실패 → 503 `1005`, 시간 초과 → 504 `1006`. 저장하지 않음
- 관리 경로 자격 증명 판정 순서 (2026-12-15 사용자 결정)
  - 적용 범위: 관리 경로(`/admin/**`·`/api/**`)는 이 순서를 ADR-011 일반 순서보다 먼저 적용. 일반 업무 경로는 ADR-011
  - 업무 쿠키(`test_token`·`jwt_token`)는 관리 경로에서 인증에 쓰지 않음 (검증·조회 대상 아님)
  1. `Authorization` 헤더가 있으면 그 헤더만 검사. `Bearer `가 아닌 형식·`Bearer ` 뒤가 빈 값·빈 헤더·검증 실패 → 401 `1001`, 관리 쿠키·업무 쿠키로 다시 시도하지 않음
     - 유효한 common Bearer = 관리 쿠키를 대신하는 자격 증명으로 계속 허용 → 허용 조건 확인으로 감 (관리 쿠키가 함께 와도 Bearer만 봄)
     - 유효한 auth 토큰 Bearer → 403 `1002` (기존 결정)
  2. `Authorization`이 없고 관리 쿠키가 있으면 관리 쿠키만 검증. 함께 온 업무 쿠키는 무시 (거절 사유도, 인증 수단도 아님). 관리 쿠키 검증 실패 → 401 `1001`
  3. `Authorization`·관리 쿠키 없이 업무 쿠키만 (하나 또는 둘) → 403 `1002`. 토큰 검증·`detail-all` 조회 없음. ADR-011 4절 2번(두 쿠키 → 401 `1001`)은 관리 경로에 적용하지 않음
  4. 아무 자격 증명도 없음 → 401 `1001`
- `detail-all` 응답 사용자 일치 (2026-12-15 사용자 결정)
  - 조회 키 = 검증된 자격 증명의 사용자 ID만 (common Bearer = `userId` 클레임, 관리 쿠키 = 쿠키 계약에서 정할 발급 근거 신원). 요청 헤더·질의 값에서 가져오지 않음
  - 응답 `user_id`가 조회 키와 다르면 응답 정보를 인가에 쓰지 않고 503 `1005`, 저장하지 않음
  - 불일치 로그에는 사유 코드와 `trace_id`만. 토큰·사용자 ID를 남기지 않음
- 함께 두는 보안 장치
  - 관리 쿠키: HttpOnly, SameSite=Strict, Path = 관리 경로, 예약 경로(`/admin`·`/api`)에서만 인식
  - 하위 서비스로 보낼 때 `Authorization`·`test_token`·`jwt_token`·관리 쿠키를 지움 (전달 경로에서 관리 쿠키를 인증에 쓰지 않음)
  - 관리 경로(`/admin/**`·`/api/**`)에는 와일드카드 CORS를 적용하지 않음 (업무 경로 CORS = Q16 별도)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 환경과 무관한 기준, 기존 common 의미와 일치
- 토큰 유효 1시간 동안 남는 권한 문제를 관리 API에서는 없앰
- 업무 쿠키(`test_token`·`jwt_token`)로는 관리 API를 부를 수 없고, Bearer는 다른 사이트가 실을 수 없어 CSRF 대상이 아님. 관리 쿠키 경로의 CSRF는 남은 위험 참고

### 감수할 것 (Negative)
- `01` 역할 전부가 게이트웨이 관리자 (최소 권한 아님 → 초기 개발 범위에서 유지, 좁히기는 보류. 남은 위험 참고)
- 업무 쿠키만 가진 사용자는 `01`이어도 관리 API를 부를 수 없음 (관리 화면 로그인 또는 common Bearer 필요)
- `Authorization` 형식이 틀리면 유효한 관리 쿠키가 있어도 거절됨 (common 필터 선례와 다름, ADR-011 4절)
- 관리 권한은 정책 표와 분리(대안 C 미채택) → 관리 API로 정책을 바꿔도 관리 권한 자체는 넓어지지 않음
- common-query 장애 중에는 관리 API·관리 화면 로그인 불가 (원천 DB 직접 수정이 우회 경로, 사용자 몫)
- 관리 API 호출마다 조회 1회 (호출이 적어 부담 작음, 추론)

### 남은 위험 (Risks)
- 개발 DB의 `01` 역할·보유자 분포는 조회하지 않음 (모름)
- SSO(auth) 관리자는 1/8 이후 별도 결정
- 업무 경로 CORS(Q16)는 미결
- 미결: 관리 쿠키 계약 — 발급 근거 신원, 서명 키 분리, 수명·만료, 로그아웃 회수, 키 회전, 세션 고정 방지. 정하기 전에는 관리 쿠키가 검증된 관리 사용자와 안전하게 묶인다고 볼 수 없음
- 미결: 관리 쿠키 경로의 CSRF 방어. SameSite=Strict는 same-site인 다른 출처(형제 서브도메인)의 요청을 막지 않고, CORS 제외는 응답 읽기만 막고 요청 전송은 막지 않음 (보고됨, 교차 검토가 인용한 Spring Security CSRF 문서 — SameSite = 보조 방어). CSRF 토큰·Origin 검사 여부, `scroll`(GET)이 읽기 전용인지 확인 필요
- [유지 / 더 좁힐 때까지 보류] `01` 전체에 정책 변경 권한을 주는 것 (최소 권한 위험). 2026-12-15 사용자 결정 = 초기 개발 범위에서 유지, 좁히기는 보류
  - 위험: `01` 보유자 누구나 라우팅·API 권한·사용량 제한 정책을 바꿀 수 있음. 보유자 수·분포는 모름 (개발 DB 미조회). 보유자 수 확인은 위험 크기를 알려 줄 뿐 이 문제를 풀지 않음
  - 미결로 남는 것: 정책 변경 관리자 집합을 `01` 일부로 좁힐지, 좁힌다면 기준(`role_identification`·사용자 지정 등)
  - 재검토 시점: 공유 개발 서버(회사 개발 서버)에서 관리 API를 쓰기 전 (7절)
- 해결됨 (2026-12-15 사용자 결정, 4절 "관리 경로 자격 증명 판정 순서"): ~~미결: 관리 경로(`/admin/**`·`/api/**`)에서 이 ADR의 "관리 쿠키 또는 common Bearer" 규칙이 ADR-011 일반 순서보다 먼저 적용되는지. 특히 Bearer 없이 `test_token`·`jwt_token`이 함께 올 때 이 ADR(업무 쿠키 → 403 `1002`)과 ADR-011(쿠키 둘 → 401 `1001`) 중 어느 쪽인지 (교차 검토 제안 = 관리 경로는 이 ADR 먼저)~~ → 관리 경로는 이 ADR 먼저, 업무 쿠키만 → 403 `1002`
- 해결됨 (2026-12-15 사용자 결정, 4절 "`detail-all` 응답 사용자 일치"): ~~미결 (제안): `detail-all` 조회 키 = 검증된 common 토큰의 `userId` 클레임만 쓰고, 응답 `user_id`가 다르면 거절 (교차 검토 제안)~~ → 결정, 불일치 503 `1005`
- 미결: 관리 쿠키 경로의 조회 키 = 관리 쿠키 계약(위 미결)에서 정할 발급 근거 신원. 계약 전에는 관리 쿠키의 사용자 일치 검사를 구현할 수 없음
- 미결: 같은 이름 쿠키·`Authorization` 중복 수신 처리 (ADR-011 남은 위험과 같은 항목)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| REG-008a | 관리 API에 자격 증명 없음 | 401 `1001` | 미확인 (#19 P4-5) |
| REG-008b | 유효한 common Bearer, 현재 `role_type_code` ≠ `01` | 403 `1002`, 저장 없음 | 미확인 |
| REG-008c | auth 토큰 또는 `test_token` 쿠키로 호출 | 403 `1002` | 미확인 |
| REG-008d | `01`이지만 `cancel_yn` ≠ N 또는 `valid_yn` ≠ Y | 403 `1002` | 미확인 |
| REG-008e | `detail-all` 실패 / 시간 초과 | 503 `1005` / 504 `1006`, 저장 없음 | 미확인 |
| REG-008f | 토큰 발급 뒤 역할이 `01`에서 바뀜 | 다음 호출부터 403 | 미확인 |
| REG-008g | `01` + 정상 사용자 | 200 | 미확인 |
| (미부여) | 위조·만료된 관리 쿠키 | 401 `1001`, 저장 없음 | 미확인 |
| (미부여) | 관리 경로, `Authorization: Basic …`(Bearer 아님) + 유효한 관리 쿠키 | 401 `1001`, 관리 쿠키로 재시도 없음, `detail-all` 호출 0건 | 미확인 |
| (미부여) | 관리 경로, `Authorization: Bearer `(빈 값) 또는 빈 `Authorization` + 유효한 관리 쿠키 | 401 `1001`, 쿠키로 재시도 없음 | 미확인 |
| (미부여) | 관리 경로, 서명 불일치·만료 Bearer + 유효한 관리 쿠키 | 401 `1001`, 쿠키로 재시도 없음 | 미확인 |
| (미부여) | 관리 경로, 유효한 common Bearer + 관리 쿠키 | Bearer만으로 판정 (관리 쿠키 검증 안 함) | 미확인 |
| (미부여) | 관리 경로, `Authorization` 없이 유효한 관리 쿠키 + `test_token`·`jwt_token` | 업무 쿠키 무시, 관리 쿠키만으로 판정 | 미확인 |
| (미부여) | 관리 경로, `Authorization`·관리 쿠키 없이 `test_token`·`jwt_token` 둘 다 | 403 `1002` (ADR-011의 401 아님), 토큰 검증·`detail-all` 호출 0건 | 미확인 |
| (미부여) | `detail-all` 응답 `user_id` ≠ 조회 키 (가짜 서버) | 503 `1005`, 저장 없음, 로그에 토큰·사용자 ID 없음 (사유 코드·`trace_id`만) | 미확인 |

## 7. 다시 검토할 조건

- SSO 관리자 로그인 도입 (1/8 이후)
- 게이트웨이 관리자를 `01` 일부로 좁혀야 할 운영 요구
- 개발 DB `01` 보유자 수 확인 결과 (위험 크기 파악용, `01` 전체 허용의 적절성 결정과는 별개)
- `01` 전체 허용의 최소 권한 문제 결정 (남은 위험 [유지 / 더 좁힐 때까지 보류]) → 공유 개발 서버(회사 개발 서버)에서 관리 API를 쓰기 전에 다시 검토
- 관리 화면 로그인(관리 쿠키) 구현 전 → 위 관리 쿠키 계약·CSRF 미결 결정
- common 역할 유형 코드 체계 변경

## 8. 참고 (References)

- `common/src/main/java/com/tradegene/common/commandservice/domain/code/Code.java`
- `common/…/domain/service/MenuAuthorityDomainService.java`·`MenuDomainService.java`
- `common/…/infrastructure/adapter/web/RoleController.java`, `common/…/infrastructure/config/SecurityConfig.java`
- `common_query/…/infrastructure/adapter/dto/UserDetailAllResponse.java`
- architect 조사 (2026-12-14, #5 노션 일지 2절)
