# ADR-001 게이트웨이 구현 방식 — Spring Cloud Gateway WebFlux

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-11 이전 — 노션 설계 문서 작성 때, 정확한 일자 기록 없음 (노션 결정 기록 표에는 12/11 행). 이 ADR은 2026-12-11 사후 기록 |
| 결정자 | 사용자 |
| 관련 | 모듈 `CLAUDE.md` 5절·7절, ai-context PAT-001·002·004·007·025, open-questions Q8·Q11·Q15, 후속 ADR-002 (DB 접근 방식) |

## 1. 배경 (Context)

- 게이트웨이 = 모든 게이트웨이 경로 요청이 지나는 한 곳. 하는 일은 업무 로직이 아니라 전달·검사
  - JWT 검증, 신원 헤더 교체, API 권한·사용량 제한 확인, `trace_id` 부여, 하위 서비스로 전달, 접근 로그
- 하위 서비스 응답이 느려질 수 있음 (DB 지연 등). 느린 API 하나가 다른 API 처리까지 막으면 안 됨 → API별 장애 격리가 목표 중 하나
- 저장소 표준은 Spring MVC (MVC 모듈 42개, starter도 MVC 기준). WebFlux 선례는 2개 (`algorithm_matching_engine`·`exture`, starter 미사용) — 확인됨(소스) (ai-context `repository-overview.md`)
- Java 버전 = 17 고정 (모듈 `build.gradle` toolchain 17, 이미지 `eclipse-temurin` 17) — 확인됨(소스)

## 2. 결정 요인 (Decision Drivers)

- 성능·장애 격리: 하위 대기 중 자원 점유, 느린 API의 영향 범위
- 기존 시스템 호환성: starter 사용 가능 여부, 기존 계약을 직접 맞추는 비용
- 개발 일정·학습 비용: reactive 코드 작성·디버깅 부담
- 운영: 블로킹 위험을 검출·감시할 수 있는지

## 3. 대안 (Alternatives)

| 기준 | A. SCG Server WebFlux | B. SCG Server MVC | C. Spring MVC + 직접 만든 프록시 |
|---|---|---|---|
| 실행 방식 | 이벤트 루프 스레드 소수(CPU 코어 수 수준)가 요청을 번갈아 처리, 기다리는 동안 스레드를 잡지 않음 | 요청 1건 = 스레드 1개 (Tomcat 기본 최대 200), 하위 응답을 기다리는 동안 스레드 점유 | B와 같음 |
| 느린 하위 API의 영향 | 대기 중에도 스레드를 잡지 않음 → 다른 API 처리에 번지기 어려움 | 느린 API로 요청이 몰리면 스레드 풀이 차서 다른 API까지 대기 → API별 타임아웃·벌크헤드로 따로 막아야 함 | B와 같음 |
| Java 17에서 대기 비용 줄이기 | 해당 없음 (원래 논블로킹) | 가상 스레드는 Java 21부터 → 이 저장소(17)에서는 못 씀 | B와 같음 |
| 게이트웨이 기능 | 경로·필터·서킷 브레이커·Redis 사용량 제한·경로별 지표를 기본 제공 | 같은 계열 기능, Server WebFlux보다 늦게 나와 필터 구성이 다름 (예: 사용량 제한 구현 방식) — 공식 문서 기준, 이 저장소에서 확인 안 함 | 경로·필터·제한·격리를 모두 직접 구현 |
| starter와 같이 쓰기 | 못 씀 (서블릿 전용 빈) | 이론상 가능하나 Kafka 연결 필수, JPA·Feign 자동 설정도 함께 들어옴, 신원 헤더 처리는 게이트웨이가 신뢰 경계를 새로 정해야 해서 starter 방식을 쓸 수 없음 → 대부분 끄거나 피해야 함 (PAT-025, 가정) | B와 같음 |
| 기존 코드 습관과의 거리 | 멂: `Mono`·`Flux`, ThreadLocal·MDC 대신 Reactor context, JPA 대신 R2DBC 또는 격리 | 가까움 | 가까움 |
| 학습·디버깅 | 어려움 (연산자, 스택 추적) | 쉬움 | 쉬움, 대신 직접 만드는 양이 가장 많음 |
| 저장소 선례 | 2개 (Thymeleaf 화면 포함) | 없음 | 없음 |
| 외부 사례 | 전달 위주 게이트웨이에서 주류 (토스 SLASH23: SCG WebFlux) | — | — |

## 4. 결정 (Decision)

- Spring Cloud Gateway **Server WebFlux** (Reactor Netty)으로 구현함
- `tradegene-starter`를 쓰지 않음 (ADR-004). 기존 시스템과의 약속은 게이트웨이가 직접 맞춤 (모듈 `CLAUDE.md` 4절)
- 요청 경로에서 블로킹 호출 금지. 하위 호출 = WebClient, Redis = reactive 클라이언트. 테스트에 BlockHound
- 선택 이유
  1. 장애 격리: 게이트웨이는 하위 응답을 기다리는 시간이 대부분 → 기다리는 동안 스레드를 잡지 않아 느린 API 하나가 전체 처리량을 깎는 경로가 구조적으로 줄어듦
  2. Java 17 제약: MVC의 대기 비용을 줄이는 가상 스레드를 쓸 수 없음
  3. 필요한 게이트웨이 기능이 Server WebFlux에 가장 오래, 가장 많이 갖춰져 있음
  4. starter를 어차피 쓰지 않음 → MVC의 가장 큰 이점(공통 라이브러리 재사용)이 사라짐
  5. 저장소에 WebFlux + Thymeleaf 화면 선례가 있음 (PAT-023)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 하위 지연이 다른 API로 번지는 경로가 줄어듦 (스레드 풀 고갈 없음)
- 경로·필터·서킷 브레이커·사용량 제한·지표를 라이브러리 기본 기능으로 조합
- 블로킹 재현·검출(BlockHound)이 검증 시나리오로 성립 → 운영 적용 협의 근거

### 감수할 것 (Negative)

- 기존 계약을 직접 구현: 공통 응답 형식(PAT-001)·오류 칸(PAT-002)·헤더 이름(PAT-004)·로그 형식(PAT-007)·지표 경로(PAT-009)
- `trace_id` 로그: ThreadLocal·MDC 방식이 맞지 않음 → 메시지에 직접 넣거나 Reactor context-propagation (Q11, 선례 없음)
- 감사 칸 작성자: `BaseEntity`의 ThreadLocal 방식 대신 요청 문맥에서 채움 (PAT-015)
- 학습·리뷰 부담: 블로킹·구독 누락·오류 전파를 따로 봄
- 테스트 형태가 기존과 다름: `WebTestClient` + `RANDOM_PORT`, 하위 서비스는 가짜 서버

### 남은 위험 (Risks)

- 기존 MSA 습관(JPA·Feign·`block()`)이 들어오면 이벤트 루프 전체가 멈춤 → 블로킹 금지 규칙·BlockHound·스레드 지표로 대응 (모듈 `CLAUDE.md` 7절)
- DB 접근 방식 미결정 → ADR-002 (Q8). 결정 전 저장소·트랜잭션 경계·연결 풀을 정하지 않음
- starter 없이 WebFlux로 기동되는 것은 로컬 테스트로 확인됨(실행) 12/15 (ADR1-001). 개발 서버 기동은 미확인 (Q15는 starter를 WebFlux에 넣으면 실패하는지에 대한 질문이라 별개)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR1-001 | 모듈 기동 | Netty로 뜨고 서블릿 컨테이너 없음, starter 의존 없음 | 확인됨(실행) 12/15 `ApiGatewayBootTest` 6건 통과 (웹 서버 = `NettyWebServer`, 서블릿·Tomcat·`DispatcherServlet`·starter 클래스 없음), 로컬 테스트 한정. `bootRun`·개발 서버 미확인 |
| ADR1-002 | 블로킹 호출을 일부러 넣은 테스트 | BlockHound가 검출해 테스트 실패 | 통과 (`BlockHoundDetectionTest` 3건, 로컬 12/18): `parallel()`·서버 이벤트 루프(`webflux-http-nio-N`)의 `Thread.sleep` → `BlockingOperationError`, `boundedElastic()` 격리는 검출 안 됨. 설치 = `blockhound` + `blockhound-junit-platform` 1.0.19.RELEASE, 테스트 JVM `-XX:+AllowRedefinitionToAddDeleteMethods`. 허용 목록 없음 (기존 테스트 검출 0건). BlockHound를 뺀 상태의 실패는 미확인 (코드 구조로만 판단) |
| ADR1-003 | 목 서버 대상 부하 테스트, 게이트웨이 경유 vs 직접 호출 | 추가 지연 수치(평균·p99, 조건 포함) 기록 | 미확인 (#26 P6-1) |
| ADR1-004 | 목 서버 하나를 느리게 만든 상태에서 다른 API 호출 | 다른 API 지연이 기준 이내 (기준값은 테스트 계획 때) | 미확인 (#26 P6-1) |
| ADR1-005 | 블로킹 코드 주입 전후 처리량 비교 | 지표로 저하 확인 → 제거 후 회복 | 미확인 (#26 P6-1) |

## 7. 다시 검토할 조건

- 저장소가 Java 21 이상으로 올라가 가상 스레드를 쓸 수 있게 될 때
- 게이트웨이에 업무 로직(응답 조합 등)이 쌓이기 시작할 때
- ADR1-002·005에서 블로킹 문제가 반복되어 유지 비용이 이점을 넘을 때
- 1주차 골격에서 WebFlux + Thymeleaf·R2DBC 조합에 문제가 생길 때 (노션 결정 기록)

## 8. 참고 (References)

- 노션 설계 문서 "API Gateway Service" — 설계 근거 3 (MVC·WebFlux 비교표)
- 노션 작업 일지 "결정 기록" 12/11 "구현 방식" 행
- ai-context `repository-overview.md`·`patterns.md` (PAT-001·002·004·007·009·015·023·025)
- Spring Cloud Gateway 공식 문서 (Server WebFlux·Server MVC)
- 토스 "토스는 Gateway 이렇게 씁니다" (SLASH23)
