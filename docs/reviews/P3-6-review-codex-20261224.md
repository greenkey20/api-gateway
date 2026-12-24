# P3-6 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | P3-6 (SDK 로그인, 게이트웨이 토큰, 서비스 라우트, 시간 제한) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4` (모델 `gpt-6-luna`), `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-24 |
| 호출 | Claude Code 메인 세션 (사용자 확인). 2회차는 같은 범위 안의 빠진 파일이라 보고만 함 |
| 입력 | 승인된 요구(P3-6 완료 조건), 결정(ADR-020, 024, 027, 028, 030, 032, 033, 034), 실제 변경(`b70c99b` 뒤의 `src`, 새 파일 포함), 테스트 결과(435건, 실패 0) |
| 읽지 않게 한 것 | 키가 든 프로필 설정 파일, `build/`, `bin/`, `CLAUDE.local.md`. 실행 기록의 명령에 이 파일을 연 것은 없음. 검토 전후 작업 파일의 변경도 없음 |
| 이전 검토 | Claude Code 하위 agent `reviewer` 2회 (REQUEST CHANGES → APPROVE) |

## 1. Codex 검토 원문 (1회차)

### 판정
REQUEST CHANGES — 하위 연결 실패 예외를 스택 로그로 기록해 내부 주소가 로그에 노출될 수 있습니다.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| R1 | Medium | `src/main/java/com/tradegene/api_gateway/exception/GatewayErrorWebExceptionHandler.java:84-85` | 하위 서비스 연결 실패 예외에 주소가 포함된 상태로 1005 처리기가 실행됨 | 1005 응답의 추가 문구는 고정값이지만, 같은 예외 `ex`를 로그에 넘겨 스택 추적과 원인 메시지를 기록함. 내부 주소가 로그에 남을 수 있음 | 하위 연결 실패 로그에서는 예외 객체 대신 오류 코드와 요청 메타데이터만 기록하거나, 주소가 제거된 안전한 분류 정보만 남김 |

### 확인했지만 문제 없던 것
- 로그인 흐름은 common 호출 후 `test_token`을 정확히 하나 확인하고 검증한 뒤에만 게이트웨이 토큰을 발급합니다. 토큰 누락·중복·검증 오류는 발급으로 이어지지 않는 구조입니다.
- 게이트웨이 토큰 검증은 HS384 전용 parser와 발급자 요구 조건을 사용하고, `exp` 누락을 별도로 거절합니다.
- common 호출 및 라우트 클라이언트에는 자동 재전송 비활성화 설정이 적용됩니다.
- 라우트 데드라인 필터가 인증 필터보다 먼저 실행되며, 응답 시작 후 오류 처리기가 이미 커밋된 응답을 덮어쓰지 않습니다.
- 로그인 응답의 `Cache-Control: no-store`, 접속 IP의 실제 remote address 사용, 라우트 오류 응답의 본문 관련 헤더 정리 코드를 확인했습니다.
- 제시된 Windows 테스트 결과는 보고 자료로만 검토했습니다. 빌드와 테스트는 실행하지 않았습니다.

### 확인하지 못한 것
- 사용자가 제공한 테스트 결과를 독립적으로 재현하지 않았습니다.
- Linux 및 개발 서버 동작, 실제 1초·10초 연결 시간 초과 결과는 확인하지 않았습니다.
- `git diff`의 기준은 요청대로 `b70c99b`로 제한했으며, 프로필 설정 파일과 금지 경로는 읽지 않았습니다.

## 2. 지적 처리

| ID | 처리 | 근거 |
|---|---|---|
| R1 | 기각 | 사실은 맞음: `GatewayErrorWebExceptionHandler`가 `1005` 로그에 예외를 함께 남기므로 내부 주소가 서버 로그에 들어갈 수 있음. 그러나 ADR-020이 ERROR 로그에 예외를 남기는 동작을 유지하기로 했고, `CLAUDE.md` 3절의 기록 금지 목록(JWT, 서명 키, 비밀번호, 요청 본문)에 서버 주소는 없음. 예외를 빼면 연결 거절, 이름 풀이 실패, 경로 없음을 로그에서 구분할 수 없음. 응답에는 주소가 나가지 않음 (`StaticRouteForwardingTest`) |

- 1회차는 새 테스트 파일과 DTO, `UserService`를 열지 않고 판정함 (실행 기록으로 확인) → 빠진 27개 파일을 지정해 2회차를 요청함

## 3. 재검토 (2회차, 빠진 파일과 R1)

### 판정
APPROVE — 이번에 지정한 파일까지 대조한 결과, 변경을 막을 결함은 확인하지 못했습니다.

### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|

### 확인했지만 문제 없던 것
- 로그인 DTO와 서비스 흐름에서 비밀번호·토큰은 `toString()`에서 제외됩니다. common 로그인 요청은 한 번만 보내며, 응답 토큰 쿠키가 없거나 비었거나 중복되거나 검증에 실패하면 게이트웨이 토큰을 발행하지 않는 흐름과 테스트가 맞습니다.
- 게이트웨이 토큰 테스트는 만료, `exp`·필수 클레임 누락, 서명·알고리즘 변조, 발급자 불일치, 발급처 간 토큰 혼용을 확인합니다.
- 라우트 타임아웃과 전달 테스트는 요청 수, 오류 상태·코드, 연결 종료를 확인합니다. 재전송 테스트는 라우트와 common 클라이언트에서 시도 횟수와 하위 수신 횟수를 따로 셉니다.
- **R1은 철회합니다.** 지정된 근거와 구현을 다시 대조했습니다. ADR-020 37행은 메서드·경로와 예외를 기록하는 기존 ERROR 로그를 유지한다고 정하고, CLAUDE.md 3절은 JWT·서명 키·비밀번호·요청 본문 기록을 금지합니다. common의 1005 처리 코드는 예외 메시지 대신 예외 클래스명만 로그에 남기므로, 내부 주소가 로그에 기록된다는 1회차 지적은 확인되지 않습니다.
- 빌드와 테스트는 실행하지 않았습니다. 제시된 테스트 결과는 사용자 제공 결과로만 취급했습니다.

### 확인하지 못한 것
- 제시된 Windows 테스트 결과 외의 Linux 실행과 개발 서버 동작.
- 사용자가 실행하지 않았다고 밝힌 실제 연결 시간 초과 조건.

### 읽은 파일
아래 27개 파일을 모두 처음부터 끝까지 읽었습니다.

- `src/main/java/com/tradegene/api_gateway/commandservice/application/dto/CommonLoginResponse.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/application/dto/UserLoginUseCaseInput.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/application/dto/UserLoginUseCaseOutput.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/application/ports/in/UserUseCase.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/application/ports/out/CommonClient.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/application/service/UserService.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/domain/dto/GatewayTokenIssueDomainServiceInput.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/domain/dto/GatewayTokenIssueDomainServiceOutput.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/domain/dto/UserLoginDomainServiceInput.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/domain/dto/UserLoginDomainServiceOutput.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/dto/CommonLoginRequest.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/dto/UserLoginRequest.java`
- `src/main/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/dto/UserLoginResponse.java`
- `src/test/java/com/tradegene/api_gateway/DevRouteConfigTest.java`
- `src/test/java/com/tradegene/api_gateway/ForwardedHeaderTest.java`
- `src/test/java/com/tradegene/api_gateway/GatewayJwtAuthenticationTest.java`
- `src/test/java/com/tradegene/api_gateway/HttpClientRetryTest.java`
- `src/test/java/com/tradegene/api_gateway/RouteDeadlineRealTimeTest.java`
- `src/test/java/com/tradegene/api_gateway/RouteDeadlineTest.java`
- `src/test/java/com/tradegene/api_gateway/ServiceRouteTest.java`
- `src/test/java/com/tradegene/api_gateway/UserLoginConnectFailureTest.java`
- `src/test/java/com/tradegene/api_gateway/UserLoginDisabledTest.java`
- `src/test/java/com/tradegene/api_gateway/UserLoginTest.java`
- `src/test/java/com/tradegene/api_gateway/commandservice/domain/service/GatewayTokenDomainServiceTest.java`
- `src/test/java/com/tradegene/api_gateway/commandservice/infrastructure/adapter/web/UserControllerTest.java`
- `src/test/java/com/tradegene/api_gateway/support/CloseBeforeSendCustomizer.java`
- `src/test/java/com/tradegene/api_gateway/support/RawDownstreamServer.java`

### R1 재판단
철회합니다. 1005의 common 실패 로그는 예외 문구나 주소를 출력하지 않고 예외 종류만 기록합니다. ADR-020 37행의 로그 유지 결정과 CLAUDE.md 3절의 기록 금지 목록에 비춰 내부 주소 노출 결함으로 볼 근거가 없습니다.

- 27개 파일을 실제로 열었는지 실행 기록으로 확인함
- R1 철회 이유 중 "예외 종류만 기록"은 `CommonClientImpl`의 로그 이야기임. R1이 가리킨 `GatewayErrorWebExceptionHandler`는 예외를 그대로 기록함 → 기각 근거는 2절의 것을 씀

## 4. 재검토 (접속 IP 헤더 수정, 2026-12-24)

- 개발 서버 확인에서 common 로그인 이력의 접속 IP가 비어 있어, 보내는 헤더를 `X-Forwarded-For`에서 `HTTP_CLIENT_IP`로 바꿈 (ADR-033)
- 입력: 이번 변경만, 전체 테스트 435건 (실패 0, 건너뜀 1 = 실제 130초 테스트)

### 판정
APPROVE — 로그인 컨트롤러가 요청의 `HTTP_CLIENT_IP`를 신뢰하지 않고 실제 접속 주소를 산출해 `CommonClientImpl`이 `HTTP_CLIENT_IP`로 전달하며, 테스트가 이 경로와 위조값 무시를 확인합니다.

### 지적
| ID | 심각도 | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|

### 확인하지 못한 것
- 빌드와 테스트는 요청대로 실행하지 않았습니다. 제공된 테스트 결과는 검토 자료로만 참고했습니다.
- 개발 서버에서 변경 후 로그인 이력의 IP 저장 여부는 문서에 서버 미확인으로 기록되어 있습니다.
