# ADR-016 CORS 처리 위치 — 전역 `CorsWebFilter` + 하위 CORS 헤더 중복 제거

| 항목 | 내용 |
|---|---|
| 상태 | 채택 (허용 주소 부분은 ADR-038로 바뀜) |
| 결정일 | 2026-12-16 |
| 결정자 | 사용자 (P2-2 계획 승인) |
| 관련 | 이슈 #7 (P2-2, SKEL-007), PAT-006, open-questions Q16, ADR-004 |

## 1. 배경 (Context)

- 확인됨(소스): 기존 MSA는 starter `WebMvcAutoConfiguration` 36~39행에서 CORS를 설정함 → `/**`, `allowedOriginPatterns("*")`, GET·POST, 모든 헤더, credentials 허용
- 게이트웨이는 starter를 쓰지 않음 (ADR-004) → 같은 정책을 WebFlux에서 직접 만들어야 함
- 하위 서비스도 자기 CORS 헤더를 붙여 돌려줌 → 게이트웨이가 또 붙이면 값이 2개가 됨. 브라우저는 `Access-Control-Allow-Origin` 값이 여러 개면 응답을 거절함
- 확인됨(실행): 중복 제거 없이 돌리면 하위 응답의 `Access-Control-Allow-Origin`·`Access-Control-Allow-Credentials`가 각각 2개가 됨 (`CorsTest`)
- 확인됨(소스): Spring Cloud Gateway `NettyRoutingFilter`는 하위 응답 헤더를 게이트웨이 응답 헤더 뒤에 `addAll`로 덧붙임 → 먼저 붙인 게이트웨이 값이 앞에 옴

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성: 화면이 지금과 같은 CORS 응답을 받음
- 게이트웨이 자체 오류 응답(401·403·404 등)도 화면이 읽을 수 있어야 함 → 오류 내용 표시
- 하위 서비스 소스를 바꾸지 않음 (CLAUDE.md 2절)

## 3. 대안 (Alternatives)

### A. 전역 `CorsWebFilter` + 기본 필터 `DedupeResponseHeader` (선택)
- 장점: 모든 요청(라우트가 없는 404, 게이트웨이 거절 응답 포함)에 CORS 헤더가 붙음. 사전 요청을 하위로 보내지 않고 게이트웨이가 바로 응답
- 단점: 하위 헤더와 겹치므로 중복 제거 설정이 따로 필요함

### B. Spring Cloud Gateway `globalcors` 설정
- 장점: 설정 파일만으로 끝남
- 단점: 라우트가 매칭될 때만 적용됨 → 게이트웨이 404 오류 응답에 CORS 헤더가 붙지 않아 화면이 오류 본문을 읽지 못함 (가정, 문서 기준. 실행 확인 안 함)

### C. 게이트웨이는 CORS를 하지 않고 하위 서비스에 맡김
- 장점: 중복 없음
- 단점: 게이트웨이 자체 응답과 사전 요청 응답에 CORS가 없음 → 화면 호출이 막힘

## 4. 결정 (Decision)

- `CorsWebFilter` 빈 1개를 모든 경로(`/**`)에 적용. 값은 starter와 같게 GET·POST, 모든 헤더, credentials 허용
- ~~허용 origin 패턴 = 설정 `gateway.cors.allowed-origin-patterns` (쉼표 목록, 지금 값 `*`). 코드에 기본값을 두지 않음~~ → 대체됨 (ADR-021, 12/16): starter처럼 코드에 `*`
- 기본 필터 `DedupeResponseHeader=Access-Control-Allow-Origin Access-Control-Allow-Credentials, RETAIN_FIRST` → 게이트웨이 값(먼저 붙은 것) 하나만 남김
- `Vary`는 목록 헤더라 중복이어도 동작에 지장이 없어 제거 대상에서 뺌

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 화면이 받는 CORS 응답이 기존과 같음
- 게이트웨이 오류 응답에도 CORS 헤더가 붙어 화면이 `errorCode`를 읽음

### 감수할 것 (Negative)
- 하위 서비스가 다른 origin 값을 보내도 게이트웨이 값이 이김 → CORS 정책의 기준은 게이트웨이

### 남은 위험 (Risks)
- ~~모든 origin + credentials 허용 위험은 그대로 (Q16 미결, 운영 전에 다시 봄)~~ → 허용한 화면 주소만 받음 (ADR-038)
- 하위 서비스가 `Access-Control-Allow-Methods`·`-Headers`까지 붙이는 경우는 테스트하지 않음 → 생기면 제거 목록에 추가
- ~~`application.properties`의 값은 모든 프로필에 함께 적용됨~~ (ADR-021로 설정이 없어짐)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| SKEL-007 | 사전 요청(GET) | 200, Allow-Origin = 요청 origin, Allow-Credentials true, Allow-Methods GET·POST | 통과 (`CorsTest`, 로컬) |
| SKEL-007 | 사전 요청(DELETE) | 403 | 통과 (`CorsTest`, 로컬) |
| SKEL-007 | 하위 서비스가 자기 CORS 헤더를 붙임 | Allow-Origin·Allow-Credentials 각 1개, 게이트웨이 값 | 통과 (하위가 다른 값을 보내도 게이트웨이 값 1개씩, `CorsTest`, 로컬 12/16) |
| SKEL-007 | 게이트웨이 오류 응답 (404·403·405·500) | Allow-Origin·Allow-Credentials 각 1개 | 통과 (`CorsTest`, 로컬 12/16) |

## 7. 다시 검토할 조건

- Q16에서 허용 origin 목록을 정할 때 (값만 바꿈)
- 하위 서비스 CORS 설정이 바뀌거나 앞단(Envoy·Kong)이 CORS를 맡게 될 때

## 8. 참고 (References)

- 코드: `commandservice/infrastructure/config/CorsConfig.java`, `application*.properties`
- 테스트: `CorsTest`
- Spring Framework 문서 "CORS — WebFlux", Spring Cloud Gateway 문서 "DedupeResponseHeader GatewayFilter Factory"
