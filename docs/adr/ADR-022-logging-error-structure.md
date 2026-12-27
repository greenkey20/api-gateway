# ADR-022 요청 기록·오류 처리 위치 — 접근 로그 필터 1개 + 전역 예외 처리기 1곳

| 항목 | 내용 |
|---|---|
| 상태 | 채택 (ADR-037로 보완: mTLS 연결 실패 기록 위치) |
| 결정일 | 2026-12-16 |
| 결정자 | 사용자 (선택지 A) |
| 관련 | P2-2, P3-5 (접근 로그), P4 (관리 API), L-4 (외부 연동 인증), ADR-006 (보완), ADR-017, ADR-019, ADR-020 |

## 1. 배경 (Context)

- 확인됨(소스): 기존 MSA는 starter `RestControllerAop`가 컨트롤러 메서드 앞뒤·예외를 로그로 남기고(`log.error("Error Occurred Adapter = …")`), `RestErrorHandler`(`@RestControllerAdvice`)가 오류 응답을 만듦
- 게이트웨이로 들어오는 요청은 종류가 여럿임
  - 하위 서비스로 넘기는 요청: 컨트롤러 없이 웹 필터 → 라우트 → 게이트웨이 필터 → 하위 서비스 → 컨트롤러 AOP·`@RestControllerAdvice`가 걸리지 않음
  - 외부 연동 요청(L-4, API 키·mTLS): 넘기는 요청과 같은 길, 인증 방식만 다름
  - 관리 API·관리 화면(P4): 게이트웨이 안 컨트롤러가 처리
- 세 종류 모두 맨 앞 웹 필터를 지나고, 처리하지 못한 예외는 모두 전역 예외 처리기(`GatewayErrorWebExceptionHandler`)로 옴
- 확인됨(소스): helm 템플릿이 모든 모듈에 `LOG_LEVEL=ERROR`, `IO_LOG_LEVEL=ERROR` → 서버에서는 WARN·INFO가 보이지 않음
- 확인됨(소스): WebFlux 입력 오류(`ServerWebInputException` 계열)는 400 `ResponseStatusException`이라 지금 처리기는 `1009`로 바꿈 → `guide/api.md`의 관리 API 입력 오류(`0001`·`0003`)와 다름
- P4에서 `@RestControllerAdvice`·AOP를 따로 두면 오류 응답 규칙과 로그가 두 곳으로 나뉨 → 지금 구조를 정함 (사용자 지적)

## 2. 결정 요인 (Decision Drivers)

- 중복 없음: 요청 기록·오류 처리 위치가 각각 한 곳
- 서버 가시성: `LOG_LEVEL=ERROR`에서도 모든 요청·거절이 보임
- WebFlux 적합성: 메서드가 `Mono`를 바로 돌려주므로 메서드를 감싸는 AOP로는 실제 처리 시간을 재지 못함
- 보안: 토큰·API 키·요청 본문 미기록 (CLAUDE.md 3절)

## 3. 대안 (Alternatives)

### A. 접근 로그 필터 1개 + 전역 예외 처리기 1곳 (선택)

- 장점: 모든 요청 종류를 같은 두 곳에서 기록·처리, P4·L-4에서 구조를 바꾸지 않음
- 단점: starter의 AOP·`@RestControllerAdvice` 모양과 다름 (WebFlux 대응으로 설명)

### B. P4 계획 때 정함

- 장점: 지금 결정할 양이 적음
- 단점: P4에서 starter처럼 `@RestControllerAdvice`·AOP를 두면 오류 응답·로그가 두 곳으로 나뉘고, 그때 처리기를 다시 고쳐야 함

## 4. 결정 (Decision)

- 요청 기록 = 접근 로그 웹 필터 1개 (ADR-006 보완, 구현 P3-5)
  - 전용 logger, `LOG_LEVEL`과 상관없이 INFO
  - ADR-006 칸에 더해: 게이트웨이 오류 코드(전역 처리기가 요청 속성에 적고 필터가 꺼냄), 호출자 구분(사용자 `user_id` / 외부 연동 클라이언트 ID)
  - 토큰·API 키·요청 본문은 기록하지 않음
  - 구현 세부 (P3-5, 칸의 뜻 = `guide/architecture.md` 3-4절)
    - 응답 전에 난 오류는 처리기가 상태를 정한 뒤(응답을 확정할 때) 남김. 필터가 끝나는 시점에는 상태가 아직 없음
    - `/metrics`의 성공(2xx) 요청은 남기지 않음 (사용자 결정: 실패만 남김 (추천, 선택), 모두 남김). 몇 초마다 와서 실제 요청을 찾기 어려워짐
    - 웹소켓은 연결이 끝날 때 1줄 (사용자 결정: 끝날 때 1줄 (추천, 선택), 연결할 때와 끝날 때 2줄). `status=101`, 시간은 연결이 열려 있던 시간 (P3-7)
    - 외부 연동 클라이언트 ID 칸은 두지 않음. Excel Add-in과 Python SDK도 사람이 로그인해 쓰므로(L-4) 호출자는 `userId`로 구분됨. 사람이 아닌 시스템 계정이 생기면 더함
- 오류 응답·오류 로그 = 전역 예외 처리기 1곳
  - 관리 API 입력 오류(`ServerWebInputException` 계열)도 여기서 `0001`·`0003`으로 바꿈 (구현 P4)
  - 처리기 로그 레벨: 4xx(`DomainException` 업무 거절·프레임워크 4xx) = WARN 한 줄(메서드·경로·코드, 스택 없음), 5xx(`DomainException` 5xx·처리하지 못한 예외) = ERROR + 스택, 경로 없음(404) = 로그 없음 (12/16 사용자 선택: A 4xx WARN·5xx ERROR (추천, 선택) / B 전부 ERROR(starter AOP와 같음) / C A + 처리기 logger만 WARN 고정)
  - 서버(`LOG_LEVEL=ERROR`)에서 4xx 거절은 처리기 WARN이 아니라 접근 로그로 봄. ERROR = 고장만 남김
- 인증 거절 사유는 `DomainException`의 원인(cause)에 `FailureReasonException`으로 담아 접근 로그까지 넘김
  - 기존 서비스의 업무 예외는 `DomainException` 하나뿐이라 게이트웨이에만 있는 클래스임
  - 이유: `DomainException`은 starter와 같은 모양(ADR-019)이라 사유 칸을 더할 수 없고, 사유를 `extraMessage`에 넣으면 응답에 나감
- 쿼리 문자열은 로그 형식(`logback-spring.xml`)에서 지움: `HTTP GET "경로?쿼리"` 모양에서 `?` 뒤만
  - Spring이 예외와 자기 로그에 이 문구를 붙임. 응답을 보내던 중의 오류는 Spring과 reactor-netty가 직접 남겨 처리기를 거치지 않음 → 처리기에서 지우면 빠지는 곳이 생김
- `@RestControllerAdvice`와 컨트롤러·서비스 AOP는 두지 않음
- mTLS 연결 단계 실패(HTTP 요청 전)는 필터·처리기에 오지 않음 → 기록 위치는 L-4에서 정함
- 관리 화면(Thymeleaf) 오류를 JSON 대신 오류 페이지로 보일지는 P4 화면 작업에서 정함

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 요청 종류가 늘어도 기록·오류 처리 위치가 그대로
- 서버에서 4xx 거절도 접근 로그로 보임
- 서버 ERROR 로그에 업무 거절이 섞이지 않음 → ERROR = 고장 신호

### 감수할 것 (Negative)

- 접근 로그 필터(P3-5)가 생기기 전까지 개발 서버(`LOG_LEVEL=ERROR`)에서 4xx 거절이 로그에 보이지 않음 (WARN 억제)
- starter(AOP가 `DomainException`도 ERROR)와 레벨이 다름
- 기존 MSA 개발자에게 AOP·`@RestControllerAdvice` 대신 필터·처리기라는 차이를 설명해야 함 (`guide/architecture.md`)

### 남은 위험 (Risks)

- 클라이언트가 로그인 본문을 보내다 끊은 것은 처리기가 WARN 1줄로 남김 (`AccessLogFilter`가 표시, P5-1). 다만 강제 종료(RST)면 reactor-netty가 연결을 정리하며 `Operator called default onErrorDropped` ERROR + 스택을 스스로 남길 수 있음 (라우트 요청도 같음). 전역 훅으로 막으면 다른 오류까지 가려지므로 두었음 → ERROR 건수로 알림을 만들 때 이 문구를 뺌
- 하위가 응답을 시작한 뒤 클라이언트가 요청 본문을 보내다 강제로 끊으면 `cancel` 대신 `aborted`로 남을 수 있음 (드묾, 미확인)
- 응답을 다 보냈는데 `complete` 대신 `cancel`로 남을 수 있음 (지표 `api-gateway.requests`도 같음)
  - 본문이 짧고 `Connection: close`인 요청에서, PC가 바빠 필터가 끝나기 전에 연결이 먼저 닫힌 경우 (로컬 `AccessLogTest`, 코어 2개와 부하)
  - `AccessLogFilter`가 필터가 끝날 때 연결이 닫혀 있으면 클라이언트가 끊은 것으로 보기 때문임. 응답 자체는 정상으로 감. 고치는 것은 미결
- 접근 로그는 요청을 처리하는 스레드가 표준 출력에 바로 씀 → 표준 출력이 밀리면 요청도 느려질 수 있음. 부하 테스트(목 서버) 때 확인
- 접근 로그 logger 레벨을 `LOG_LEVEL`과 분리하지 않으면 서버에서 접근 로그가 사라짐 → LOG-003 테스트로 막음

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| LOG-001 | 거절된 요청 1건 | 접근 로그 1줄에 상태·게이트웨이 오류 코드, 토큰·본문 없음 | 통과 (로컬 12/24 `AccessLogTest`) |
| LOG-002 | 관리 API 칸 형식 오류 | 400, `0003` | 미확인 (P4) |
| LOG-003 | `LOG_LEVEL=ERROR` | 접근 로그는 출력됨 | 통과 (로컬 12/24 `AccessLogTest`) |
| LOG-004 | 처리기 로그 레벨 | 4xx 거절 WARN 1줄·스택 없음, 5xx ERROR + 스택, 404 로그 없음, 토큰·쿠키 값 없음 | 통과 (로컬 `GatewayErrorLogTest` 6건, 12/16) |
| LOG-005 | 쿼리가 붙은 요청의 1005, 1006, 9999, 응답 중 오류 | ERROR 로그에 쿼리 없음, 예외 내용은 한 번만 남음 | 통과 (로컬 12/26 `GatewayErrorLogTest`) |

## 7. 다시 검토할 조건

- 감사 목적의 요청 기록 보관 요구, 또는 외부 연동(L-4) 방식이 TLS 단계 인증으로 정해질 때

## 8. 참고 (References)

- starter `aop/RestControllerAop.java`, `exception/RestErrorHandler.java`, `resources/logback-spring.xml`
- helm `templates/*/deployment.yaml` (`LOG_LEVEL`)
