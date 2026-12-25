# BlockHound

## 1. 정의 (Definition)

- 논블로킹으로 표시된 스레드(Reactor `parallel()`, Netty 이벤트 루프 등)에서 블로킹 호출(`Thread.sleep`·소켓·파일 I/O·락 대기 등)이 일어나면 `BlockingOperationError`를 던지는 Java 에이전트
- 출처: reactor/BlockHound README·`docs/quick_start.md` (https://github.com/reactor/BlockHound)

## 2. 왜 생겼나 (Why It Exists)

- WebFlux는 적은 수의 이벤트 루프 스레드가 모든 요청을 번갈아 처리함 → 한 곳에서 스레드가 멈추면 그 스레드가 맡은 모든 요청이 같이 늦어짐
- 블로킹 호출은 컴파일러·코드 리뷰로 놓치기 쉬움 (라이브러리 안쪽에 숨어 있음) → 실행 중에 잡는 장치가 필요함

## 3. 작동 원리 (How It Works)

- JVM 에이전트로 설치되어 블로킹 메서드(`Thread.sleep`, `FileInputStream.read`, `Unsafe.park` 등 기본 목록)의 바이트코드에 검사를 끼움
- 호출 순간 현재 스레드가 "논블로킹 스레드"(Reactor `NonBlocking` 표시, Netty 이벤트 루프 등)이면 오류를 던짐
- 허용 목록(`allowBlockingCallsInside`)으로 특정 메서드 안의 블로킹은 통과시킬 수 있음 → 넣은 만큼 검출이 약해짐
- JDK 13 이상은 native 메서드 재정의가 막혀 `-XX:+AllowRedefinitionToAddDeleteMethods` JVM 옵션이 필요함 (README "JDK13+ support", 임시 우회라고 적혀 있음)
- `blockhound-junit-platform`을 테스트 의존에 두면 JUnit 시작 때 자동 설치됨

## 4. 이 프로젝트 적용 (Tradegene Application)

- 모듈 `CLAUDE.md` 7절 "이벤트 루프에서 블로킹 호출 금지"를 테스트로 강제 (ADR-001)
- 모든 테스트에서 자동 설치. 예외는 리눅스의 난수 읽기 `sun.security.provider.NativePRNG$RandomIO.readFully` 1개 (`support/SecureRandomBlockHoundIntegration`, ADR-002)
  - `/dev/urandom`은 기다리지 않고 값을 주지만 파일 읽기라서 검출됨. `UUID.randomUUID()`와 DB 드라이버의 로그인이 이 메서드를 부름
  - Windows는 난수를 다른 방법으로 얻어 이 클래스가 없음
- 운영 코드에는 넣지 않음 (테스트 의존만)

## 5. 관련 코드 (Code Reference)

- 설정: `build.gradle` `testImplementation` `io.projectreactor.tools:blockhound`·`blockhound-junit-platform` (`blockhoundVersion`), test 태스크 `jvmArgs '-XX:+AllowRedefinitionToAddDeleteMethods'`
- 테스트: `src/test/java/com/tradegene/api_gateway/BlockHoundDetectionTest.java`
  - `parallel_스케줄러_sleep_검출`: `parallel()`에서 `Thread.sleep` → `BlockingOperationError` (설치되지 않으면 오류가 나지 않아 이 테스트가 실패함)
  - `이벤트_루프_필터_sleep_검출`: 테스트 전용 GlobalFilter가 서버 이벤트 루프(`webflux-http-nio-N`, 리눅스에서 epoll을 쓰면 `webflux-http-epoll-N`)에서 sleep → 검출, 요청은 5xx
  - `boundedElastic_격리_sleep_통과`: `subscribeOn(Schedulers.boundedElastic())` 안의 sleep은 검출 안 됨 (불가피한 블로킹의 격리 수단, `CLAUDE.md` 7절)

## 6. 대안과 비교 (Alternatives and Trade-offs)

| 방법 | 장점 | 단점 |
|---|---|---|
| BlockHound (테스트) | 실제 실행 경로의 블로킹을 자동 검출 | 테스트가 지나간 경로만 잡음, JVM 옵션 필요 |
| 코드 리뷰·정적 검사 | 실행 없이 봄 | 라이브러리 안쪽 블로킹을 놓침 |
| 운영 스레드 지표 (이벤트 루프 대기 시간) | 운영 중 발견 | 이미 장애가 난 뒤 앎 |

## 7. 실패 시나리오 (Failure Scenarios)

| 상황 | 증상 | 대응 |
|---|---|---|
| 이벤트 루프에서 `block()`·JDBC·`Thread.sleep` | 그 테스트가 `BlockingOperationError`로 실패, 요청 경로면 5xx | `boundedElastic()`으로 격리하거나 논블로킹 API로 바꿈 (검토된 설계 + 주석) |
| 설치가 조용히 빠짐 (의존·JVM 옵션 삭제) | 블로킹이 있어도 모든 테스트 통과 | `parallel_스케줄러_sleep_검출`이 실패해 드러남 (BlockHound를 뺀 상태로 실제로 돌려 보지는 않음, 코드 구조로 판단) |
| 테스트가 지나지 않는 경로의 블로킹 | 검출 안 됨 | 기능마다 요청 경로 통합 테스트를 둠 (Q20) |
| JDK를 올림 | JVM 옵션이 사라져 기동 실패 가능 (JDK 13부터 deprecated 경고) | JDK 변경 때 BlockHound 설치 방식 다시 확인 |
| 첫 실제 검출 기록: 스레드 이름 가정 | 계획의 `reactor-http-`와 달리 서버 이벤트 루프는 `webflux-http-nio-N` (하위 호출 클라이언트 쪽이 `reactor-http-nio-N`) | 실제 값으로 단언 (P2-3 실행 결과) |

## 8. 면접 설명 (Interview Explanation)

- WebFlux 게이트웨이는 코어 수만큼의 이벤트 루프 스레드로 모든 요청을 처리해서, 한 군데 블로킹이 전체 지연으로 번집니다. 그래서 테스트 JVM에 BlockHound를 자동 설치해 이벤트 루프에서 블로킹 호출이 일어나면 테스트가 실패하게 했습니다. BlockHound가 정말 켜져 있는지도 일부러 sleep을 넣은 테스트로 확인하고, `boundedElastic()`으로 격리한 경우는 통과하는 것까지 고정했습니다. 한계는 테스트가 지나간 경로만 잡는다는 점이라 기능마다 실제 요청 경로를 타는 통합 테스트를 둡니다.

## 9. 관련 용어 (Related Terms)

- Event Loop, Blocking, Reactor (Mono·Flux), `BlockingOperationError`, `Schedulers.boundedElastic()` (`docs/glossary.md`)
