# C-10 교차 리뷰 — Codex

| 항목 | 내용 |
|---|---|
| 작업 | C-10 (기존 서비스 패턴에 맞추기와 자동 검사) |
| 검토 도구 | Codex CLI `codex-cli 0.177.4` (모델 `gpt-6-luna`), `codex exec --sandbox read-only --ephemeral` (WSL), 2026-12-25 |
| 호출 | Claude Code 메인 세션 (사용자 확인) |
| 입력 | 승인된 요구(엔티티와 Store의 모양, 등록/수정 기록 칸, 한국 시각), 결정(ADR-002, 018, 019, 039), 실제 변경(커밋 전 `src`와 SQL 초안, 새 파일 포함), 테스트 결과(WSL 848건, 실패 0, 건너뜀 1) |
| 읽지 않게 한 것 | 키가 든 프로필 설정 파일, `CLAUDE.local.md`, `docs/verification/`, 상위 폴더. 이 파일들을 뺀 사본에서 실행함 |
| 이전 검토 | Claude Code 하위 agent `reviewer` 2회 (1회차 REQUEST CHANGES, 2회차 APPROVE WITH COMMENTS) |
| 용어 | 원문의 "감사 기록", "감사 시각"은 이 저장소의 "등록/수정 기록 칸"과 그 시각임 |

## 1. Codex 검토 원문

### 판정

APPROVE WITH COMMENTS — 저장과 감사 기록 동작은 요구에 맞지만, ArchUnit이 `StoreImpl`의 “저장만” 규칙을 충분히 강제하지 않습니다.

### 지적

| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| R1 | Medium | `src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java:491` | `StoreImpl`에 `_set`, `_check`, `_valid` 접두사가 없는 업무 검증·변환 메서드나 저장 외 메서드를 추가 | 규칙이 특정 이름의 보조 메서드만 금지합니다. 따라서 설명과 요구의 “저장만”을 위반해도 ArchUnit이 통과할 수 있습니다. Store 포트도 `save` 메서드만 갖는지는 검사하지 않습니다. | `StoreImpl`에서 허용할 메서드 집합을 명시적으로 제한하고, Store 포트도 `save(entity)` 외 메서드가 생기면 실패하도록 규칙을 보완하세요. |

### 확인했지만 문제 없던 것

- `@EnableR2dbcAuditing`과 `ReactiveAuditorAware`가 설정되어 있고, Context의 로그인 아이디가 없거나 비어 있거나 공백이면 오류를 반환합니다.
- 감사 시각을 `Asia/Seoul` 기준으로 마이크로초까지 자릅니다. 등록 기록은 `@InsertOnlyProperty`로 수정 SQL에서 제외됩니다.
- 동시성 테스트는 서로 다른 Context 값으로 저장을 겹치게 한 뒤 등록자·수정자 섞임을 확인하도록 구성되어 있습니다.
- `ApiStoreImpl`은 현재 `apiRepository.save(api)`만 호출합니다. 라우트 상수 변경과 SQL 초안의 시각 표현도 확인한 범위에서 일관됩니다.

### 확인하지 못한 것

- 테스트는 직접 실행하지 않았습니다. 전달된 결과(`./gradlew --offline clean build`, 848건 성공)는 보고 내용으로만 확인했습니다.
- 개발 DB와 개발 서버 동작은 미검증 상태입니다.

## 2. 지적 처리

| ID | 처리 | 근거 |
|---|---|---|
| R1 (이름이 다른 보조 메서드, 저장 외 메서드) | 일부 채택 | 채택: `StoreImpl`에는 포트에 있는 메서드만 두는 규칙을 더함(`databaseStoreImplMustOnlyHavePortMethods`). 근거와 예외 서비스는 ADR-018 4절. 고치기 전 `ApiStoreImpl`에서 실패하는 것도 확인함 |
| | 기각한 부분 | Store 포트에 `save(entity)`만 허용하는 것. 기존 Store에도 `saveAll`, `delete` 등이 있어 기존 패턴보다 좁아짐 |

- 테스트 (WSL, JDK 17): 전체 852건, 실패 0, 건너뜀 1. 그 뒤 규칙의 이유 문구만 고치고 `*Architecture*` 153건을 다시 통과함

## 3. 재검토

2026-12-25, 같은 도구와 방식. 바뀐 테스트 코드와 ADR-018만 다시 봄.

### 판정 (APPROVE / APPROVE WITH COMMENTS / REQUEST CHANGES와 한 줄 이유)

**APPROVE WITH COMMENTS** — 직접 선언된 보조 메서드는 잡지만, 상속한 보조 메서드까지 막는지는 확인되지 않습니다.

### R1 해소 여부

**부분 해소.** `StoreImpl`의 직접 선언 메서드 각각을 구현 포트의 메서드와 이름·인자로 비교하고, private 보조 메서드와 추가 인자 오버로드를 잡는 위반 픽스처도 추가했습니다. `save(entity)`만 허용하지 않기로 한 기각도 타당합니다. 규칙이 포트 계약을 검사하므로 `saveAll`, `delete` 같은 포트 메서드는 허용하는 편이 기존 패턴과 맞습니다.

### 새 지적

| ID | 심각도 | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| R2 | Low | `src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java:550-553` | `StoreImpl`이 포트에 없는 public 보조 메서드를 상위 클래스에서 상속함 | 규칙이 `areDeclaredInClassesThat()`로 구현 클래스에 직접 선언된 메서드만 검사합니다. 상속한 메서드는 대상에서 빠질 수 있습니다. | 상속 메서드도 제한할 의도가 있다면 해당 경우의 픽스처를 추가하고 규칙 범위를 보완하세요. |

### 확인하지 못한 것

- 전체 테스트와 `*Architecture*` 테스트는 **미실행**입니다. 제공된 실행 결과만 확인했습니다.
- `ArchitectureRules`는 상속한 보조 메서드가 있는 경우를 별도로 검사하는지 확인하지 못했습니다.

### 새 지적 처리

| ID | 처리 | 근거 |
|---|---|---|
| R2 (상속한 보조 메서드) | 고치지 않음 | 이 모듈에는 다른 클래스를 상속한 `StoreImpl`이 없음. 확인한 기존 9개 서비스 중에는 `market_indicator_management`에만 11개 있고 참고 모듈에는 없음. 이 모듈에 생기면 규칙을 넓힘. 한계는 ADR-018 "남은 위험"에 적음 |

## 4. 두 번째 묶음 검토

| 항목 | 내용 |
|---|---|
| 도구와 방식 | 1절과 같음 (`codex-cli 0.177.4`, 읽기 전용, 2026-12-25) |
| 입력 | 승인된 요구(`RouteService`와 `RouteDomainService`의 역할, DTO에 엔티티를 담지 않음, `JwtConfig`의 오류 문구), 결정(ADR-018, 036, 039), 커밋 전 `src`의 diff(새 파일과 지운 파일 포함), 테스트 결과(WSL 870건, 실패 0, 건너뜀 1) |
| 읽지 않게 한 것 | 모든 `application*.properties`, `CLAUDE.local.md`, `docs/verification/`, 목록에 없는 문서. 필요한 파일만 담은 사본에서 실행함 |
| 이전 검토 | Claude Code 하위 agent `reviewer` 2회 (1회차 REQUEST CHANGES, 2회차 APPROVE) |

#### 판정
APPROVE — 승인된 요구와 대조했을 때 동작 변경이나 모듈 규칙 위반을 찾지 못했습니다.

#### 지적
| ID | 심각도(High/Medium/Low) | 파일:줄 | 재현 조건 | 원인 | 권고 |
|---|---|---|---|---|---|
| 없음 | — | — | — | — | — |

#### 확인했지만 문제 없던 것
- `RouteService.reload()`의 적재 직렬화와 독립 구독 구조는 유지됐고, `RouteDomainService.load()`의 `timeout`은 조회 뒤, `publishOn`은 검증·반영 앞에 있습니다.
- `RouteService`는 `ApiReader`·`RouteCacheStore`를 직접 참조하지 않으며, 엔티티 입력 DTO도 제거됐습니다.
- ArchUnit 규칙은 `application.service`의 `Reader`·`Store` 의존과 DTO의 `domain.model` 의존을 각각 막습니다. 위반 픽스처와 적합 픽스처가 있어 규칙의 대상 누락·거짓 통과 가능성도 확인했습니다.
- `JwtConfig`의 설정 조회 실패는 설정 값이 든 원인을 붙이지 않고, 키 길이 오류도 설정 이름과 알고리즘 정보만 문구에 포함합니다.
- 발급자 상수 이동, `trace_id` 주석·테스트 이름 변경은 검토한 ADR 및 모듈 규칙과 충돌하지 않습니다.
- 전달된 테스트 결과는 `./gradlew --offline clean build` 870건, 실패 0, 건너뜀 1건으로 확인했습니다. 제가 테스트를 실행한 것은 아닙니다.

#### 확인하지 못한 것
- 개발 서버 검증은 미실행 상태이며, `gateway.route.source` 기본값 `properties`에서 적재하지 않는다는 제한을 확인했습니다.
- `RouteDeadlineRealTimeTest` 1건은 건너뛴 것으로 전달됐습니다.

#### 지적 처리

- 지적이 없어 고친 것 없음
