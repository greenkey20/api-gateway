# WebFlux, Mono와 Flux

## 1. 정의 (Definition)

- WebFlux: 스프링의 논블로킹 웹 프레임워크. 결과를 기다리는 동안 스레드를 붙잡지 않음
- `Mono<T>`: 나중에 결과를 **0개 또는 1개** 주는 타입
- `Flux<T>`: 나중에 결과를 **0개 이상 여러 개** 주는 타입
- 이벤트 루프: 적은 수의 스레드가 여러 요청을 번갈아 처리하는 방식. 이 게이트웨이에서는 Netty가 돌림
- 출처: Spring Framework 문서 "Web on Reactive Stack", Project Reactor 참고 문서

## 2. 왜 생겼나 (Why It Exists)

- 기존 서비스(Spring MVC)는 요청 1건이 스레드 1개를 끝까지 씀. DB나 다른 서비스를 기다리는 동안에도 그 스레드는 다른 일을 하지 못함
- 게이트웨이는 하는 일의 대부분이 하위 서비스의 응답을 기다리는 것임. 느린 서비스 하나를 기다리느라 스레드가 다 묶이면 다른 서비스로 가는 요청까지 멈춤
- WebFlux는 기다리는 동안 스레드를 돌려주고, 응답이 오면 이어서 처리함

## 3. 작동 원리 (How It Works)

### `List`를 바로 돌려주지 않는 이유

- 메서드가 `List<Api>`를 돌려주려면 돌려주는 순간에 값이 다 있어야 함 → DB 응답이 올 때까지 스레드가 멈춤
- `Flux<Api>`는 "결과가 오면 이렇게 처리한다"는 순서만 먼저 돌려줌 → 스레드는 바로 다른 일을 함

### 기존 서비스와 비교

| 하려는 일 | 기존 서비스 (common `UserReader`) | 게이트웨이 (`ApiReader`) |
|---|---|---|
| 번호로 1건 찾기 | `User findByUserId(Long userId)` | `Mono<Api> findByApiId(Long apiId)` |
| 조건으로 여러 건 찾기 | `List<User> findByCancelYnOrderByUserIdDesc(String cancelYn)` | `Flux<Api> findByCancelYn(String cancelYn)` |
| 1건이 없을 때 | `null` | 빈 `Mono` |
| 여러 건이 없을 때 | 빈 `List` | 빈 `Flux` |
| SQL이 나가는 때 | 메서드를 부를 때 | 구독할 때 |

- 여러 건을 한꺼번에 써야 하면 `collectList()`로 `Mono<List<Api>>`를 만듦

### 구독 (subscribe)

- `Mono`와 `Flux`는 만들기만 해서는 아무 일도 하지 않음. 누군가 구독해야 실행됨
- 컨트롤러와 필터가 돌려준 `Mono`는 WebFlux가 구독함. 그래서 업무 코드에서 `subscribe()`를 직접 부를 일은 거의 없음

### `null`과 빈 `Mono`의 차이

- 기존 서비스는 받은 값이 `null`인지 `if`로 확인함
- 빈 `Mono`는 뒤에 이어 붙인 `map`, `flatMap`이 **실행되지 않고** 조용히 끝남. 없을 때의 처리는 `switchIfEmpty`로 적어야 함

```java
// 기존 서비스의 모양
User user = userReader.findByUserId(userId);
if (user == null) {
    throw new DomainException(ErrorInfo.ERROR_0003, "...");
}

// 같은 일을 WebFlux로 쓴 모양
apiReader.findByApiId(apiId)
        .switchIfEmpty(Mono.error(() -> new DomainException(ErrorInfo.ERROR_0003, "...")))
        .flatMap(api -> ...);
```

### 요청을 따라다니는 값

- 기존 서비스는 `trace_id`와 로그인 아이디를 스레드에 묶어 둠 (`WorkContextHolder`)
- WebFlux는 처리 도중 스레드가 바뀌므로 스레드에 묶으면 값을 잃거나 다른 요청의 값을 읽음. 그래서 Reactor Context에 넣음 (`contextWrite`로 넣고 `deferContextual`로 읽음)

## 4. 이 프로젝트 적용 (Tradegene Application)

- 게이트웨이의 실행 방식 (ADR-001). DB는 R2DBC, 하위 서비스 호출은 `WebClient`를 씀
- 요청 경로에서 `block()`, JDBC, `Thread.sleep`을 쓰지 않음. 테스트에서는 BlockHound가 잡음 (`blockhound.md`)
- 웹 어댑터의 메서드는 `Mono`를 돌려줌 (ArchUnit 규칙)

## 5. 관련 코드 (Code Reference)

- 조회 포트: `ApiReader`, `ApiReaderImpl`
- 여러 건을 모아서 쓰는 곳: `RouteDomainService.load()`의 라우트 적재 (`collectList()`)
- 하위 호출과 Context 읽기: `CommonClientImpl.login` (`Mono.deferContextual`)
- Context 넣기: `TraceIdFilter`

## 6. 대안과 비교 (Alternatives and Trade-offs)

| 방법 | 장점 | 단점 |
|---|---|---|
| WebFlux | 기다리는 동안 스레드를 쓰지 않음 | 코드 모양이 기존 서비스와 다름, 블로킹 호출 하나가 여러 요청을 늦춤 |
| Spring MVC | 기존 서비스와 같은 모양, `if`와 `for`로 씀 | 기다리는 요청마다 스레드 1개가 묶임 |

- 비교 전체와 선택 이유는 ADR-001

## 7. 실패 시나리오 (Failure Scenarios)

| 상황 | 증상 | 대응 |
|---|---|---|
| 돌려받은 `Mono`를 버림 (`apiStore.save(api);`만 적음) | 오류 없이 저장되지 않음 | 돌려받은 `Mono`를 `flatMap`이나 `then`으로 이어서 끝까지 돌려줌 |
| 이벤트 루프에서 블로킹 호출 | 그 스레드가 맡은 다른 요청도 멈춤 | BlockHound가 테스트를 실패시킴 |
| 빈 `Mono`의 처리를 적지 않음 | 없는 번호인데 오류 없이 빈 응답이 나감 | `switchIfEmpty`로 오류를 냄 |
| `contextWrite`를 값을 읽는 코드보다 앞쪽에 붙임 | 값이 없는 것으로 읽힘 | 읽는 코드보다 뒤에(아래에) 붙임. Context는 구독하는 쪽에서 앞쪽으로 전달됨 |

## 8. 면접 설명 (Interview Explanation)

- 게이트웨이는 대부분의 시간을 하위 서비스 응답을 기다리는 데 씁니다. 스레드를 요청마다 하나씩 쓰면 느린 서비스 하나가 스레드를 모두 묶어 다른 요청까지 멈출 수 있어 WebFlux를 골랐습니다. 메서드는 값 대신 `Mono`나 `Flux`를 돌려주고, 구독할 때 실행됩니다. 대신 블로킹 호출이 하나만 섞여도 영향이 크므로 테스트에서 BlockHound로 검출합니다.

## 9. 관련 용어 (Related Terms)

- WebFlux, Reactor, Event Loop, Reactor Context, R2DBC, BlockHound (`docs/glossary.md`)
