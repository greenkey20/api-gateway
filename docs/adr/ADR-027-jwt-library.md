# ADR-027 JWT 검증 라이브러리 — jjwt 0.11.5 (common·auth와 같은 버전) + 알고리즘 고정은 직접 구현

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-22 |
| 결정자 | 사용자 (추천안 선택, D1) |
| 관련 | P3-1, ADR-029 (서명 키 위치), ADR-028 (인증 필터 형태) |

## 1. 배경 (Context)

- P3-1에서 common 발급 JWT(HS512)를 게이트웨이가 검증해야 함. 서명 계산·비교를 직접 짜면 실수 하나가 보안 구멍이 되므로 라이브러리를 씀
- 저장소에서 JWT 라이브러리를 쓰는 모듈은 common·auth 둘뿐이고 둘 다 jjwt 0.11.5 (확인됨(소스): `common/build.gradle` 31·70~72, `auth/build.gradle` 36·75~77). 다른 모듈·starter에는 없음 (확인됨(소스): 각 모듈 `build.gradle`·Java import 검색)
- 업무 PC Gradle 오프라인 캐시에 jjwt 0.11.5는 있고 jjwt 0.12.x·nimbus-jose-jwt·spring-security는 없음 (확인됨(소스): 캐시 폴더 목록)
- jjwt 0.11.5는 기본적으로 토큰 헤더의 `alg`를 따라 검증함 → 같은 키로 HS256 서명한 토큰도 통과할 수 있음 (가정 → 6절 AUTH-008로 확인). 개발 서버는 common·auth 서명 키가 같아(보고됨, ADR-029) auth 토큰을 common 토큰으로 오인할 위험이 있음

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성·인계: 팀이 이미 쓰는 라이브러리·버전
- 운영 복잡성: 오프라인 빌드 환경에 추가 작업 없음
- 보안: 알고리즘 고정·만료 필수를 확실히 강제할 수 있어야 함
- 이벤트 루프: I/O 없는 CPU 계산이어야 함

## 3. 대안 (Alternatives)

### A. jjwt 0.11.5 (선택)
- 장점: common·auth와 같은 라이브러리·버전 → 인계자가 나란히 비교 가능. 캐시에 있음
- 단점: 알고리즘 고정·`exp` 필수를 우리 코드로 넣어야 함

### B. jjwt 0.12.x
- 장점: 알고리즘 고정 API가 더 쉬움
- 단점: 캐시에 없어 한 번 온라인으로 받아야 함, 0.11과 사용법이 달라 기존 코드와 비교가 어려움

### C. nimbus-jose-jwt
- 장점: 지원 범위가 넓음
- 단점: 저장소 선례 없음, 캐시에 없음

### D. spring-security-oauth2-jose
- 단점: Spring Security가 따라 들어와 자동 설정 영향 점검 필요, 캐시에 없음

### E. JDK HMAC 직접 구현
- 단점: 파싱·상수 시간 비교 등을 직접 짜는 보안 위험

## 4. 결정 (Decision)

- A 채택. `build.gradle`: `jjwtVersion` "0.11.5", `implementation jjwt-api`, `runtimeOnly jjwt-impl·jjwt-jackson` (common과 같은 모양)
- 라이브러리 기본 동작에 기대지 않고 직접 강제: HS512만 허용(헤더 `alg`를 믿지 않음), `zip` 헤더 거절, `exp` 필수, 시각 오차 허용 0 → 세부 규칙 = `guide/authentication.md`
- 검증기(`JwtParser`)는 설정에서 한 번 만들어 재사용 (`JwtConfig`)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 빌드 환경 변경 없음, 기존 코드와 같은 라이브러리

### 감수할 것 (Negative)
- 알고리즘 고정 코드를 우리가 유지해야 함 → 테스트(AUTH-008)로 지킴

### 남은 위험 (Risks)
- 0.11.5는 구버전 → 사내 취약점 점검 결과 모름. 문자열 키 API 관련 취약점 보고는 `Key` 객체를 쓰는 이번 설계와 무관할 것으로 봄 (가정)
- 암호 라이브러리 첫 호출의 클래스 적재가 이벤트 루프에서 일어남 → BlockHound 테스트로 확인

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR27-001 | `gradlew.bat --offline build` | 온라인 내려받기 없이 의존 해석·빌드 성공 | 통과 (업무 PC `gradlew.bat --offline build`, 12/22) |
| ADR27-002 | `alg` = none·HS256(같은 키)·RS256 토큰 (AUTH-008) | 401 `1001`, 하위 0건 | 통과 (로컬 12/22, 248건 / 실패 0) `CommonJwtAuthenticationTest` AUTH-008 3건. 기본 파서는 같은 키 HS256을 통과시킴(`JwtConfigTest` 관찰) |
| ADR27-003 | `exp` 없는 토큰 | 401 `1001` | 통과 (로컬 12/22, 248건 / 실패 0). 라이브러리 기본은 통과시킴(`JwtConfigTest` 관찰) → `AuthenticationDomainService`가 거절 |

## 7. 다시 검토할 조건

- common·auth가 jjwt 버전을 올릴 때
- 사내 취약점 점검에서 0.11.5가 지적될 때

## 8. 참고 (References)

- `common/build.gradle`, `auth/build.gradle` (읽기만)
- jjwt 0.11.5 README (`JwtParserBuilder`, `SigningKeyResolver`)
