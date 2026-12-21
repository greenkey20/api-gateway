# P2-3 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | C-5 (교차 리뷰 샘플), 대상 = P2-3 변경 (예약 경로 필터·테스트 기반) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4`, `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-21 |
| 호출 | Claude Code 메인 세션 (사용자 승인) |
| 입력 | 승인된 요구(SKEL-004·008·009, ADR-008 4절)·계획(ADR-024·025)·실제 diff(`git diff f016064 8101747 -- src`)·테스트 결과(156건 / 실패 0) |
| 이전 검토 | Claude Code 하위 agent `reviewer` 3회 (REQUEST CHANGES → APPROVE WITH COMMENTS → APPROVE) |

## 1. Codex 검토 원문

- 원문의 "감시기" = 외부 연결 차단기 (`support/LoopbackOnlyHttpClientConfiguration`, 용어집)

### 판정

APPROVE WITH COMMENTS — 예약 경로 필터와 전달 테스트는 요구를 잘 다루지만, 외부 통신 감시기의 loopback 판정은 실제 연결 주소를 확실히 제한하지 않습니다.

### 지적

| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| X-1 | Medium | `src/test/java/com/tradegene/api_gateway/support/LoopbackOnlyHttpClientConfiguration.java:48-53,79-80` | `localhost`가 loopback이 아닌 주소로 해석되는 환경에서 테스트 라우트를 `localhost`로 지정 | 감시기가 요청 URI의 호스트 문자열만 허용합니다. 2차 검사도 채널 주소의 `getHostString()`을 비교하므로 실제 IP가 loopback인지 보장하지 못할 수 있습니다. 그 경우 테스트 트래픽이 외부로 나가도 감시기가 차단하지 못합니다. | 연결 시 실제 해석된 IP 주소가 loopback인지 확인하고, 확인할 수 없으면 차단하도록 보완합니다. |

### 확인했지만 문제 없던 것

- 예약 경로 필터는 context path를 제외한 경로의 `valueToMatch()`를 기준으로 판정하고, 대소문자·빈 조각·경로 매개변수·점 조각·디코딩된 구분자 우회를 거절합니다.
- 예약 경로 테스트는 404·오류 코드와 목 서버 수신 0건을 함께 확인하며, `/apix` 전달과 게이트웨이 헬스 경로도 확인합니다.
- 정적 라우트 테스트는 목 서버 응답의 상태·본문 바이트·Content-Type 및 업무 헤더 전달을 확인합니다.
- BlockHound 테스트는 이벤트 루프에서 `Thread.sleep`을 실행해 오류가 검출되고 하위 요청이 전달되지 않는지를 검사합니다.
- `MainConfigRouteTest`는 테스트 라우트 없이 기본 설정의 라우트가 비어 있는지 확인합니다.
- 사용자가 제공한 Windows `gradlew.bat --offline build` 결과는 156건 통과로 보고됐습니다. 직접 실행하지 않았습니다.

### 확인하지 못한 것

- 연결 감시기의 2차 채널 차단 경로는 제공된 검증 자료에서 미확인으로 남아 있습니다.
- BlockHound 의존성을 제거했을 때 SKEL-008 테스트가 실패하는지는 제공된 결과에 포함되지 않았습니다.
- 개발 서버 동작은 미검증으로 알려져 있습니다.
- 테스트는 직접 실행하지 않았습니다.
## 2. 채택·기각 (Claude Code 메인 세션)

| ID | Codex 심각도 | 판단 | 근거 |
|---|---|---|---|
| X-1 | Medium | 채택 (심각도 Low로 조정) → 보완 | 확인됨(소스): 차단기는 요청 URI 호스트 문자열(`LoopbackOnlyHttpClientConfiguration.java` 48·79~80행)과 채널 대상 `getHostString()`(96~98행)만 비교하고 실제 IP를 보지 않음. `CorsTest`가 라우트 주소를 `http://localhost:<port>`로 둠(81행) → 이름이 loopback이 아닌 IP로 풀리면 차단기를 지나 연결될 수 있음. 다만 hosts 파일이 비정상일 때만 생기고 목 서버는 `127.0.0.1`에 바인딩하므로 실제 위험은 낮음. Claude `reviewer` 3회에서 지적되지 않은 항목 |

- 보완안: 허용 목록을 IP 리터럴(`127.0.0.1`·`::1`)로 좁히고 `CorsTest` 라우트·목 서버 주소를 `127.0.0.1`로 바꿈 → 이름 풀이 자체가 없어짐. 테스트 코드만 바뀜 (SVN 대상 아님)
- 확인하지 못한 것 3개는 P2-3 미검증 목록과 같음 (새 항목 없음)

- 보완 (사용자 선택 = 보완): 허용 목록에서 `localhost` 제거 → IP 문자열 `127.0.0.1`·`::1`·`[::1]`만, `CorsTest` 목 서버·라우트 주소 `127.0.0.1`. 용어 "감시기" → "외부 연결 차단기" (용어집 행 추가)
- 테스트: Windows `gradlew.bat --offline build` 156건 / 실패 0 / 오류 0 (`CorsTest` 7건·`ExternalCallGuardTest` 1건 포함, 로컬 2026-12-21)

## 3. Codex 재검토 (같은 조건, 2026-12-21)

#### 판정
APPROVE — 호스트 이름 허용을 제거해 X-1의 우회 가능성을 막았습니다.

#### X-1 해소 여부
해소 — 허용 목록이 `127.0.0.1`, `::1`, `[::1]`만 포함하고, 그 외 호스트는 연결 전에 거절됩니다. `localhost`를 쓰던 목 서버 주소도 IP 문자열로 변경했습니다(차단기 설정 (`src/test/java/com/tradegene/api_gateway/support/LoopbackOnlyHttpClientConfiguration.java:38`), CorsTest (`src/test/java/com/tradegene/api_gateway/CorsTest.java:69`)).

#### 새 지적

없음

#### 확인하지 못한 것
- 작업 트리 변경 상태와 소스·문서 diff를 확인했습니다. 테스트는 직접 실행하지 않았으며, 전체 빌드 결과는 제공된 실행 내역을 기준으로만 확인했습니다.

## 4. 사용자 최종 판정

- 통과 (2026-12-21)
