# ADR-025 테스트 외부 통신 0건 — 목 서버 + 테스트 전용 외부 연결 차단기

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-18 |
| 결정자 | 사용자 (선택지 B) |
| 관련 | P2-3 (SKEL-004·SKEL-009), 모듈 `CLAUDE.md` 8절 "밖으로 나가는 통신 없음" |

## 1. 배경 (Context)

- 모듈 `CLAUDE.md` 8절: 테스트는 하위 서비스·사용자 조회를 가짜 서버로, 밖으로 나가는 통신 없음. 이를 확인·강제하는 장치가 없었음
- 확인됨(소스): 테스트 의존에 DB·Redis·WebClient 대상이 없음 → 지금 밖으로 나갈 수 있는 클라이언트는 게이트웨이 전달 HttpClient뿐
- 확인됨(소스): `CorsTest`가 reactor-netty `HttpServer` 목 서버 + `@DynamicPropertySource` 라우트 형태를 이미 씀. MockWebServer·WireMock은 오프라인 Gradle 캐시에 없음

## 2. 결정 요인 (Decision Drivers)

- 보안·운영: 공용 개발 서버·외부로 테스트 트래픽이 나가지 않게
- 오프라인 빌드: 새 의존 없이

## 3. 대안 (Alternatives)

### A. 구성 확인만 (의존 없음 + 라우트 주소 전부 localhost)
- 단점: 사람이 지켜야 함, 위반을 테스트가 잡지 못함

### B. A + 테스트 전용 외부 연결 차단기 (선택)
- 장점: loopback 밖 연결이 생기면 그 테스트가 실패, 자기 검증 테스트로 장치 자체를 확인
- 단점: 새 바깥 클라이언트(WebClient·Redis·R2DBC)가 생길 때마다 감시를 붙여야 함

### C. A + OS 방화벽으로 막고 수동 1회 실행
- 단점: 사용자 PC 설정 변경, 증거가 수동

## 4. 결정 (Decision)

- B 채택
- 목 서버 = `support/MockDownstreamServer` (reactor-netty, `127.0.0.1`·임의 포트, 새 의존 없음). 정적 라우트는 테스트의 `@DynamicPropertySource`에만 둠 (src/main 설정에 라우트 없음, ADR-007)
- 차단기 = `support/LoopbackOnlyHttpClientConfiguration` (`HttpClientCustomizer`, 테스트 자동 설정 `AutoConfiguration.imports`로 모든 테스트 컨텍스트에 적용)
  - 1차: `doOnConnect`에서 요청 주소 호스트가 `127.0.0.1`·`::1`(IP 문자열)이 아니면 연결 전에 예외. `localhost` 같은 이름은 허용하지 않음 (hosts 설정에 따라 loopback 밖 IP로 풀릴 수 있음, 교차 리뷰 X-1 반영) → 테스트 라우트 주소는 `127.0.0.1`
  - 2차: `doOnChannelInit`에서 loopback 밖 대상이면 세고 채널을 닫음
  - 문자열 비교만 (이름 풀이 없음 → 블로킹 없음)
- 구성 확인 = `MainConfigRouteTest` (src/main 설정만의 컨텍스트에 라우트 0개)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 전체 테스트 통과 = 게이트웨이 전달 경로의 외부 연결 0건

### 감수할 것 (Negative)
- 감시 범위 = 게이트웨이 전달과 common 호출의 HttpClient, R2DBC 접속 주소 (`support/LoopbackOnlyConnectionFactoryConfiguration`, 2026-12-25 추가). Redis는 만들 때 같은 감시를 붙임

### 남은 위험 (Risks)
- 2차 차단 경로는 1차가 늘 먼저 막아 실행으로 확인하지 못함 (미확인)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| SKEL-004 | 정적 라우트 → 목 서버 | 본문·상태·업무 헤더 그대로 | 통과 (`StaticRouteForwardingTest` 5건, 로컬 12/18) |
| SKEL-009 | 라우트 uri `http://192.0.2.1:9` | 5xx, 차단기 거절 1건, loopback 밖 채널 0 (200ms 유지) | 통과 (`ExternalCallGuardTest`, 로컬 12/18) |
| SKEL-009 | 전체 테스트 | 차단기 거절로 실패하는 테스트 없음 | 통과 (156건 / 실패 0, 로컬 12/18) |
| ADR25-001 | src/main 설정만의 컨텍스트 | 라우트 0개 | 통과 (`MainConfigRouteTest`, 로컬 12/18) |

## 7. 다시 검토할 조건

- 새 바깥 클라이언트(WebClient·Redis·R2DBC·Testcontainers)가 테스트에 들어올 때

## 8. 참고 (References)

- `src/test/java/com/tradegene/api_gateway/support/`
- `src/test/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- RFC 5737 (문서용 주소 `192.0.2.0/24`)
