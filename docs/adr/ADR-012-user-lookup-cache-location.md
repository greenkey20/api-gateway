# ADR-012 사용자 조회 캐시 위치 — 인스턴스 메모리 (Redis 미사용)

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-14 |
| 결정자 | 사용자 (architect 추천안 승인) |
| 관련 | 이슈 #5 (P1-4)·#13 (P3-4, AUTH-014~017), open-questions Q14·Q17, `docs/ai-context/redis.md`, 첫 제안서 `docs/proposals/api_gateway_proposal.md` (Redis 캐시안) |

## 1. 배경 (Context)

- auth 토큰에는 사번·역할이 없어 common-query `/api/user/detail-all` 조회 + 짧은 TTL 캐시로 보강 (CLAUDE.md 3절)
- 캐시를 어디에 둘지, Redis 장애 시 어떻게 할지(AUTH-017) 미결. 첫 제안서는 "Redis에 캐시"였으나 결정된 적 없음
- 확인됨(소스·문서)
  - 이 모듈의 Redis 용도 = 정책 변경 신호·사용량 제한 (CLAUDE.md 1절)
  - 다른 서버 조회 결과를 인스턴스 메모리에 TTL로 보관한 선례: `risk_management/…/EvaluationService.java:302-325` (`ConcurrentHashMap`, 60초, 찾지 못한 결과는 보관 안 함)
  - 참고 모듈의 Redis 사용은 동기 `RedisTemplate`, 오류 대체 없음, 타임아웃 미설정 (`MarketIndicatorCacheReaderImpl.java`, `KrxMarketOrderCacheReaderImpl.java`)

## 2. 결정 요인 (Decision Drivers)

- 보안: 신원 확인은 원천 조회로만, 캐시 장애가 인증 결과를 바꾸지 않을 것
- 장애 격리: Redis 장애가 인증 장애로 번지지 않을 것
- 성능: 이벤트 루프 블로킹 금지 (CLAUDE.md 7절)
- 일정·운영 복잡성

## 3. 대안 (Alternatives)

### A. 인스턴스 메모리 캐시만 (선택)
- 장점: Redis 장애와 무관, 선례 있음, 단순
- 단점: 인스턴스 N대면 조회 N배, 인스턴스마다 TTL 동안 값이 다를 수 있음

### B. Redis 공유 캐시 + 장애 시 직접 조회
- 장점: 인스턴스 간 공유
- 단점: Redis 장애 때 common-query 부하 집중, Redis 타임아웃만큼 지연 추가

### C. Redis 공유 캐시 + 장애 시 거절
- 장점: 동작이 분명
- 단점: 캐시(성능 장치) 장애로 auth 토큰 사용자 전체 차단 → fail closed를 지나치게 넓힘

### D. 메모리 + Redis 두 단계
- 장점: 적중률 최고 / 단점: 복잡, 1/8에 과함

## 4. 결정 (Decision)

- 사용자 조회 결과는 각 인스턴스 메모리에 짧은 TTL로 보관. Redis에 두지 않음
- 실패·시간 초과·`cancel_yn = Y`·`valid_yn = N` 결과는 보관하지 않음
- 비동기형 캐시(`Mono`·`CompletableFuture` 값 보관)만 씀. 동기 캐시의 계산 잠금처럼 이벤트 루프를 붙잡는 방식은 쓰지 않음 (이벤트 루프를 막지 않기 위한 조건일 뿐, 같은 사용자 동시 조회를 묶는 것까지 보장하지는 않음)
- 캐시 미적중 → `detail-all` 직접 조회. 성공하면 통과, 실패 → 503 `1005`, 시간 초과 → 504 `1006` (대체값 없음)
- TTL 값·동시 조회 묶기(Q17)는 P3-4에서 정함 (이 ADR 범위 밖). TTL은 사용자 비활성·역할 변경 반영을 얼마나 늦춰도 되는지와 함께 정함
- 관리 API 인가 조회는 캐시하지 않음 (ADR-010)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- Redis 상태와 무관하게 인증 결과가 같음 → AUTH-017 "Redis 장애" 경우가 사라짐
- Redis 의존이 신호·사용량 제한 두 곳으로 줄어듦

### 감수할 것 (Negative)
- 인스턴스 수만큼 common-query 조회 증가 (1/8 범위에서는 작음, 추론. 복제 수 = ADR-002 U9 미결)
- TTL 동안 사용자 비활성·역할 변경 반영 지연 (B·C도 같음)

### 남은 위험 (Risks)
- 인스턴스 메모리 상한 미정 → P3-4에서 최대 건수·퇴출·만료 항목 정리 방식 정함 (TTL만으로는 최대 점유량이 보장되지 않음). 정한 값의 확인 = 6절 ADR12-P1
- 동시 조회 묶기 미결(Q17): 묶지 않으면 같은 사용자 동시 미스가 각각 `detail-all`을 부르고, `detail-all` 안의 동기 Feign 호출(portfolio-query)까지 부하가 커짐 (`docs/ai-context/auth.md` 1.5절). 정한 방식의 확인 = 6절 ADR12-P2·P3
- 반영 지연 상한 미결: TTL이 정해지기 전에는 철회된 역할·비활성 사용자가 캐시 적중으로 통과할 수 있는 최대 시간을 말할 수 없음. 정한 TTL의 확인 = 6절 ADR12-P4
- 미결: `detail-all` 응답 `user_id` 일치 조건(ADR-010 4절, 2026-12-15 관리 인가에 결정)을 auth 토큰 보강 조회(이 ADR)에도 같게 적용할지 (조회 키 = auth 토큰 `sub`)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| AUTH-017 | Redis 중지 상태에서 auth 토큰 요청 | 캐시 적중 → 통과 / 미적중 → `detail-all` 직접 조회 (성공 통과, 실패 503 `1005`, 시간 초과 504 `1006`). Redis 상태와 무관하게 같은 결과 | 미확인 (#13 P3-4) |
| ADR12-001 | 조회 실패 뒤 같은 사용자 재요청 | 실패 결과를 보관하지 않아 다시 조회 | 미확인 |
| (미부여) | TTL 만료 뒤 같은 사용자 요청 | 캐시 미적중 → `detail-all` 다시 조회 | 미확인 |
| ADR12-002 | BlockHound 켠 테스트에서 캐시 경로 | 블로킹 검출 없음 | 미확인 |

- 추후 검증 조건 (P3-4 결정 뒤 기대 결과 확정, #13). 아래 ID는 이 ADR 안에서만 쓰는 임시 이름 → P3-4 완료 조건에 옮길 때 정식 ID로 바꿈. 지금은 조건만 적고 값을 정하지 않음

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR12-P1 | 서로 다른 사용자 키가 최대 건수를 넘게 들어옴 (높은 cardinality) | P3-4에서 정할 최대 건수·퇴출 방식대로 퇴출, 보관 건수가 상한을 넘지 않음, 만료 항목 정리 | 미정 (P3-4 결정 뒤 기입) · 미확인 |
| ADR12-P2 | 같은 사용자 동시 미스 n건 (인스턴스 1대) | P3-4 묶기 결정에 따른 `detail-all` 호출 수 (묶음 = 1건 / 안 묶음 = n건) | 미정 (P3-4 결정 뒤 기입) · 미확인 |
| ADR12-P3 | 진행 중이던 조회가 실패로 끝난 뒤 같은 사용자 재요청 | 실패 결과를 공유·보관하지 않고 다시 조회 | 미정 (P3-4 결정 뒤 기입) · 미확인 |
| ADR12-P4 | 캐시 적중 상태에서 원천의 역할 회수·`valid_yn = N` 변경 직후 / TTL 경과 뒤 | TTL 안에서는 이전 값으로 통과할 수 있음 (최대 지연 = P3-4에서 정할 TTL) / TTL 경과 뒤 다시 조회해 반영 | 미정 (P3-4 결정 뒤 기입) · 미확인 |

## 7. 다시 검토할 조건

- 인스턴스 수가 늘어 common-query 조회 부하가 문제가 됨 (지표로 판단)
- auth 토큰에 사번·역할 클레임이 추가됨 → 조회 자체 제거
- P3-4(#13)에서 TTL·최대 건수·퇴출·동시 조회 묶기를 정함 → 6절 ADR12-P1~P4 기대 결과를 확정하고 P3-4 완료 조건에 넣음

## 8. 참고 (References)

- `risk_management/src/main/java/com/tradegene/risk_management/commandservice/application/service/EvaluationService.java`
- `docs/ai-context/redis.md`, `docs/proposals/api_gateway_proposal.md`
- architect 조사 (2026-12-14, #5 노션 일지 2절)
