# ADR-013 사용량 제한 저장소(Redis) 장애 시 동작 — 1/8까지 통과(fail-open)

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-14 |
| 결정자 | 사용자 (architect 추천안 승인) |
| 관련 | 이슈 #5 (P1-4)·#21 (P4-7)·#20 (P4-6, SYNC-003), open-questions Q14, ADR-007, ADR-002 (U3·U9) |

## 1. 배경 (Context)

- 사용량 제한 카운터는 Redis에 둠 (CLAUDE.md 1절). 한도 = API별 전체 한도 (보고됨, `docs/proposals/api_gateway_schema_draft.md` 3절)
- Redis 장애·지연 시 요청을 통과시킬지 거절할지 미결 (Q14)
- 확인됨(소스, 저장소 기존 모듈 소스 기준): Redis 장애 처리 관례 없음. 참고 모듈은 예외 전파·타임아웃 미설정, 타임아웃을 명시한 모듈은 500ms(`bond_algorithm`)·50ms(`market_indicator_management`)
- 확인됨(지정 버전 아티팩트, 2026-12-14 `javap -c -p`로 바이트코드 확인. 소스 jar·실행 확인 아님)
  - 버전: `spring-cloud-dependencies:2025.0.3` pom의 `spring-cloud-gateway.version` = 4.3.5 → 클래스 위치 `org.springframework.cloud:spring-cloud-gateway-server:4.3.5` jar (gradle 캐시)
  - 클래스·메서드: `org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter#isAllowed(String, String)`
  - 오류 처리 1 (Redis 명령 실패): `ReactiveStringRedisTemplate.execute(...)` 결과에 `Flux.onErrorResume` → 람다 `lambda$isAllowed$0`가 `[1, -1]`(허용, 남은 토큰 -1)을 돌려줌 → 허용 응답
  - 오류 처리 2 (그 밖의 예외): 메서드 전체 `catch (Exception)` → `new RateLimiter.Response(true, 헤더(남은 토큰 -1))` → 허용 응답
  - 로그: 1은 `ERROR` "Error calling rate limiter lua", 2는 `ERROR` "Error determining if user allowed from redis" (commons-logging, 예외 포함). `trace_id` 없음, 오류 지표 증가 코드 없음
  - 결론: 기본 동작 = 통과. 단 이 ADR 4절의 WARN·`trace_id`·지표 조건은 기본 동작으로 충족되지 않음
  - 재현: 위 jar에서 `RedisRateLimiter.class`를 꺼내 `javap -c -p`로 `isAllowed`·`lambda$isAllowed$0` 확인
- 확인됨(지정 버전 아티팩트, `javap -constants`): `io.lettuce:lettuce-core:6.6.0.RELEASE`의 `io.lettuce.core.RedisURI.DEFAULT_TIMEOUT` = 60(초). 이 모듈의 Boot 설정을 거친 최종 적용값은 실행 미확인
- 1/8까지 조회 API만, 개발 서버만 (ADR-007)

## 2. 결정 요인 (Decision Drivers)

- 장애 격리: Redis 하나가 업무 API 전체를 멈추지 않을 것 (프로젝트 목표)
- 보안 원칙의 범위: CLAUDE.md 3절 fail closed는 신원 확인(인증·사용자 조회) 대상. 사용량 제한은 보호 장치
- 운영: 장애를 바로 알 수 있을 것
- 일정

## 3. 대안 (Alternatives)

### A. 통과(fail-open) + 짧은 타임아웃 + 지표·경고 (선택)
- 장점: 업무 조회가 Redis에 묶이지 않음, 라이브러리 기본 동작과 같음 (확인됨(지정 버전 아티팩트), 1절)
- 단점: 장애 동안 남용·폭주 보호 없음

### B. 거절(fail-closed)
- 장점: 한도 초과 없음
- 단점: Redis 장애 = 제한 정책이 걸린 모든 API 장애, 장애 격리 목표와 반대, 새 오류 코드 필요 (`1005` 뜻 = 하위·사용자 조회 서비스)

### C. 장애 중 인스턴스 메모리로 낮춰 제한 (전체 한도 / N)
- 장점: 보호 일부 유지
- 단점: 인스턴스 수 N 미정(U9) → 값 없이 계산 불가 (대체값 금지), 복잡

### D. API별 선택 (정책 표에 장애 시 동작 칸)
- 장점: 주문·CUD 연결 때 API마다 다르게
- 단점: P1-2 표 변경 필요, 1/8에 과함

## 4. 결정 (Decision)

- 2027-01-08까지: 사용량 제한 판정 중 Redis 오류·시간 초과 → 제한 없이 통과
- 조건
  - Redis 명령 타임아웃을 설정으로 명시 (기본값에 기대지 않음). 값은 P4-6·P4-7 설정 때 정함 (선례 50~500ms)
  - 판정 오류마다 WARN 로그(`trace_id` 포함) 1줄 + 오류 지표 증가
  - 1004 응답은 Redis가 정상이고 한도를 넘었을 때만
  - WARN·`trace_id`·지표 조건은 라이브러리 기본(ERROR, `trace_id`·지표 없음)으로 충족되지 않음 → 구현 방식은 P4-7에서 정함 (미결)
- 이 결정은 CLAUDE.md 3절 fail closed의 예외가 아님: 사용량 제한은 신원 확인이 아님. 인증·사용자 조회는 그대로 실패 시 거절
  - 전제: 사용량 제한 판정은 인증·API 권한 확인 뒤 (CLAUDE.md 1절 흐름). 실제 필터 순서는 구현 테스트로 확인 (미확인)
- 관련 동작 (ADR 없이 기존 결정의 귀결, SYNC-003): Redis 장애 중 정책 동기화는 주기적 재적재로 계속 반영, 관리 API 쓰기는 DB 커밋 뒤 성공 + 발행 실패 WARN·지표, Redis 복구 시 재구독 + 즉시 재적재. DB 불가 시 동작은 ADR-002 U3

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- Redis가 업무 경로의 단일 장애점이 되지 않음
- 장애를 지표·로그로 바로 확인

### 감수할 것 (Negative)
- Redis 장애 동안 한도 보호 없음 (1/8 범위 = 조회 API·개발 서버라 영향 작음, 추론)

### 남은 위험 (Risks)
- 타임아웃 미설정 시 통과 전 최대 수십 초 대기 (Lettuce 6.6.0 기본 60초 확인됨(지정 버전 아티팩트), 이 모듈 최종값 실행 미확인) → 설정 필수, 테스트로 확인
- 공용 Redis인지 모름 → 공용이면 키 접두어·부하 확인 필요
- 미결: 장애 중 통과를 허용할 최대 시간·경보 임계치·대응자 (한도 = API별 전체 한도라 장애 중 전체 보호가 사라짐)
- 미결: 재적재 주기(ADR-002 U3·U9·U12) 미정 → SYNC-003 반영 상한과 철회된 권한이 인스턴스별로 남는 최악 시간 계산 불가

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| RATE-004 | Redis 중지 또는 명령 시간 초과 중 제한 정책이 있는 조회 API 호출 | 통과, 추가 지연 ≤ 설정한 Redis 타임아웃, WARN 로그(`trace_id`) 1줄, 오류 지표 증가 | 미확인 (#21 P4-7) |
| RATE-005 | Redis 복구 뒤 한도 초과 | 429 `1004` | 미확인 |
| (미부여) | Redis 장애 중 미인증 요청 | 401 `1001`, 하위 호출 0건 | 미확인 |
| SYNC-003 | Redis 끊김 중 관리 API로 정책 변경 | 200 + 발행 실패 WARN·지표, 모든 인스턴스가 재적재 주기 안에 반영, 게이트웨이 경로는 Redis 장애로 거절하지 않음, 복구 시 재구독 + 즉시 재적재 | 미확인 (#20 P4-6) |

## 7. 다시 검토할 조건

- 주문·CUD API 연결 전 (ADR-007 재검토와 같은 시점) → D(API별 선택) 검토
- 운영 적용 협의 (남용 위험이 큰 외부 연동)

## 8. 참고 (References)

- `docs/ai-context/redis.md`, `docs/proposals/api_gateway_schema_draft.md`
- `bond_algorithm`·`market_indicator_management` `application*.properties` (Redis 타임아웃 선례)
- architect 조사 (2026-12-14, #5 노션 일지 2절)
