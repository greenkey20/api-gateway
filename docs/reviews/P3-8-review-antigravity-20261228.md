# P3-8 교차 리뷰 — Antigravity (요청문만 있음)

| 항목 | 내용 |
|---|---|
| 작업 | P3-8 (인증 감사에서 찾은 것 고치기) |
| 상태 | 검토 전. 2026-12-28 14:45 뒤 사용자가 실행하고, SVN 커밋 전에 마침 |
| 실행 방법 | Windows 앱에서 모듈 폴더를 열고 아래 요청문을 붙여 넣음. 앞뒤로 `git status --short`를 비교함 |

## 0. 요청문

````markdown
너는 이 저장소(api_gateway, Spring Cloud Gateway Server WebFlux)의 독립 코드 리뷰어다. 다른 리뷰어(Claude)가 검토한 변경을 다시, 독립적으로 검토한다. 파일을 고치지 말고 읽기만 한다.

## 규칙
- 먼저 `AGENTS.md`, `CLAUDE.md`를 읽는다. `../` 상위 폴더 문서, `docs/verification/`, `CLAUDE.local.md`, `application-dev·test·prod.properties`는 열지 않는다.
- 비밀 값(서명 키, 토큰, 비밀번호)과 IP는 출력에 쓰지 않는다.
- 답은 한글, 식별자는 영어. 짧게 쓴다.
- 실행하지 않은 것을 실행했다고 쓰지 않는다. 테스트를 돌릴 수 없으면 "미실행"으로 적는다.
- 실행해도 되는 명령은 아래 `git diff`와 `git show`뿐이다. 파일을 만들거나 고치지 않고, 브랜치를 바꾸지 않는다.

## 실제 diff
`git diff 50ea77b 738dd53 -- src`에 해당하는 변경. 작업 폴더에는 이 뒤의 다른 작업(P4-2) 변경이 섞여 있을 수 있으므로, 아래 파일은 작업 폴더에서 열지 않고 `git show 738dd53:<경로>`로 읽는다. 그 밖의 `src` 파일도 같다.
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/gateway/JwtAuthenticationFilter.java`
- `src/main/resources/logback-spring.xml`
- `src/test/java/com/tradegene/api_gateway/`의 `CommonJwtAuthenticationTest`, `WebSocketRouteTest`, `ForwardedHeaderTest`, `GatewayErrorLogTest`, `AccessLogTest`

## 승인된 요구
- A1: 클라이언트가 `Connection` 헤더에 무엇을 적어도 검증한 신원 헤더(`user_id`, `employee_number`), `trace_id`, 작업 대상 헤더(`entity_id`, `portfolio_id`)가 하위로 감. 웹소켓 연결도 그대로 됨. 요청은 거절하지 않음
- A2: 하위 실패(1005, 1006, 9999)와 응답을 보내던 중의 오류에서 쿼리 문자열이 로그에 남지 않음. 예외 내용은 그대로 한 번만 남음
- A3: 라우트로 온 `HTTP_CLIENT_IP`를 하위로 보내지 않음
- `AccessLogTest`: 테스트를 동시에 돌리거나 PC가 바쁠 때 다른 테스트의 늦은 로그나 짧은 제한 시간 때문에 실패하지 않게 함 (테스트만 고침)
- 하지 않기로 한 것: A4(쿠키 POST의 Origin), A5(ASCII가 아닌 로그인 아이디)는 고치지 않음

## 승인된 계획의 요점
- `src/main`은 `JwtAuthenticationFilter.java`와 `logback-spring.xml`만 바꿈. 새 클래스 없음
- `Connection`은 뺄 이름을 고르지 않고 `Upgrade`만 남김 (따옴표가 든 값은 라이브러리가 다르게 읽음)
- 쿼리는 로그 형식에서 지움 (Spring과 reactor-netty가 직접 남기는 로그는 처리기를 거치지 않음)

## 기존과 다른 점
| 항목 | 기존 서비스 | 이번 변경 |
|---|---|---|
| 로그 형식 | 메시지와 예외를 그대로 찍음 | `HTTP GET "경로?쿼리"`의 `?` 뒤만 지움. 한 줄 형식은 같음 |
| `Connection` 헤더 | 해당 없음 | 게이트웨이 안에서 `Upgrade`만 남김 |
| `HTTP_CLIENT_IP` 헤더 | common과 auth가 받은 값을 로그인 이력의 접속 IP로 저장 | 게이트웨이 라우트로 온 값은 지움 (A3) |

## 결정 기록
- `docs/adr/ADR-005-sanitize-scope.md`, `docs/adr/ADR-022-logging-error-structure.md`, `docs/adr/ADR-033-gateway-token.md` (ADR33-009)

## 실제 테스트 결과 (WSL, JDK 17)
- 고치기 전 코드에 새 테스트를 돌림: A1 4건, A2 4건, A3 1건 실패. 표준이 아닌 메서드 이름 2건은 정규식을 넓히기 전 형식에서 실패
- 고친 뒤 `./gradlew --offline build`: 1001건, 실패 0, 건너뜀 1 (`RouteDeadlineRealTimeTest`, 실제 시간 130초). 같은 소스를 WSL 디스크로 복사해 돌림
- `AccessLogTest`(70건)를 코어 2개에 묶고 부하 4개를 준 상태로 되풀이함

  | 실패 종류 | 고치기 전 (3번) | 고친 뒤 (3번) | 검토 지적 반영 뒤 (2번) |
  |---|---|---|---|
  | 5초 안에 줄이 안 나옴 | 1 | 0 | 0 |
  | 같은 연결의 다음 요청이 20초 시간 초과 | 3 | 0 | 0 |
  | 본문이 짧은 `Connection: close` 응답이 `end=cancel`로 남음 | 5 | 6 | 1 |

## 알려진 미해결 (이번 범위 밖, 사용자에게 따로 보고)
- 두 번째 줄의 원인은 reactor-netty 1.2.18의 결함(이슈 4361, 1.3.8에서 고쳐짐). 게이트웨이 코드 없이도 재현됨. 테스트는 `/metrics`를 다른 연결로 보내 피함. `docs/ai-context/open-questions.md` Q27
- 세 번째 줄은 `AccessLogFilter`가 응답을 다 보낸 뒤 연결이 이미 닫혔으면 `cancel`로 적는 것. `src/main`의 동작이라 테스트를 느슨하게 하지 않고 둠. ADR-022 "남은 위험"
- 개발 서버에서는 확인하지 않음

## 볼 것
- 보안: `Connection`과 `HTTP_CLIENT_IP` 처리에 빠져나갈 길이 있는지, 인증 필터를 거치지 않고 하위로 가는 경로가 있는지
- 요구 충족: 테스트가 요구를 정말 증명하는지, 거짓으로 통과할 수 있는지
- 로그: 정규식이 놓치는 모양, 정상 로그를 망가뜨리는 경우, 예외가 빠지거나 두 번 찍히는 경우
- WebFlux: 이벤트 루프 블로킹, 필터 순서. 테스트 안정성: 포트, 타이밍, 경쟁
- 모듈 규칙 위반 (`CLAUDE.md` 3, 4, 7, 8절), "기존과 다른 점" 표에 없는 차이

## 출력 형식 (마크다운, 이 형식만)
### 판정
APPROVE / APPROVE WITH COMMENTS / REQUEST CHANGES 중 하나와 한 줄 이유
### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
### 확인했지만 문제 없던 것
### 확인하지 못한 것
````
