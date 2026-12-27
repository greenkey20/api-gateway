# ADR-019 공통 예외·응답 클래스 — starter와 같은 패키지 배치·모양·`extraMessage`

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-16 |
| 결정자 | 사용자 (선택지 A) |
| 관련 | P2-2, C-8, ADR-014 (4절 `0001`·`0003` `extraMessage` 줄 대체), ADR-015 (위치 규칙 보완), ADR-017 (4절 `1009` `extraMessage` 줄 대체), ADR-018 (보완), PAT-002·PAT-036 |

## 1. 배경 (Context)

- C-8 뒤에도 공통 클래스 4개가 팀 관례와 달랐음 (12/16 사용자 지적)
  - `DomainException`을 `commandservice/domain/model`에 둠 → 팀에서 `domain/model`은 DB 표·JPA 엔티티에 대응함
  - `DomainException` 모양이 starter와 다름: starter는 생성자 4개(빈 것·`Throwable`·`ErrorInfo`·`ErrorInfo, String`)와 예외 문구 `문구 - 추가`. 게이트웨이는 생성자 2개 + `extraMessage` 칸 따로
  - `extraMessage`를 starter보다 적게 내보냄: 추가 문구 없으면 null, 있으면 추가 문구만
- 확인됨(소스): 표준 모듈은 자체 예외 패키지를 두지 않고 starter `com.tradegene.exception`(`ErrorInfo`·`DomainException`·`ErrorDto`·`RestErrorHandler`)과 `com.tradegene.web`(`ApiResponse`)을 씀. 표준 모듈 `domain/model`은 엔티티가 아닌 클래스가 3개뿐
- 확인됨(소스): starter `RestErrorHandler` 23~31행은 `DomainException`의 `extraMessage`에 `ex.getMessage()`를 넣음 → 추가 문구 없으면 오류 문구, 있으면 `문구 - 추가`
- C-8이 놓친 이유: C-8은 계층 안 클래스 모양(lombok·애노테이션·이름)을 비교했고, 공통 클래스가 어느 패키지에 있어야 하는지는 비교하지 않음. `DomainException` 차이는 사용자에게 묻지 않고 "정한 차이"로 적어 둠 (code-conventions 3.6)

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성: 인계받는 개발자가 starter와 같은 자리·모양으로 찾을 수 있음
- 응답 정보량: starter보다 줄이지 않음 (사용자 지적: 줄일 특별한 이유 없음)
- 기계 확인: 사람이 다시 놓치지 않게 ArchUnit으로 막음 (CLAUDE.md 6절, 같은 종류 지적이 두 번째)

## 3. 대안 (Alternatives)

### A. starter와 같은 배치·모양 (선택)
- `com.tradegene.api_gateway.exception` = `ErrorInfo`·`DomainException`·`ErrorDto`·전역 예외 처리, `com.tradegene.api_gateway.web` = `ApiResponse`
- 장점: starter와 1:1로 대응함. `domain/model`의 뜻을 지킴
- 단점: `commandservice` 뼈대 밖에 패키지가 2개 생김 → 위치 규칙(ADR-015)을 넓혀야 함

### B. `commandservice` 안 새 폴더 (예: `domain/exception`)
- 장점: 뼈대 안에 머묾
- 단점: 팀 선례가 없는 폴더

## 4. 결정 (Decision)

- A 채택
- `DomainException` = starter와 같은 모양 (생성자 4개, 칸 `errorInfo` 하나, 예외 문구 규칙 같음). `ErrorDto` = `@Setter @Getter`만 (starter와 같음)
- `extraMessage` = starter `RestErrorHandler`와 같게 `DomainException`의 예외 문구
  - `DomainException(ErrorInfo)` → 오류 문구
  - `DomainException(ErrorInfo, "칸")` → `오류 문구 - 칸`
  - 프레임워크 거절 `1003`·`1009`도 `DomainException(ErrorInfo)`와 같게 오류 문구 (프레임워크 사유 문구는 넣지 않음)
- `9999`(그 밖 예외)는 이 ADR에서 바꾸지 않음 → 같은 날 ADR-020에서 starter와 같게 예외 원문으로 정함
- `BaseEntity`와 `CommonUtil`도 같은 이유로 starter와 같은 배치에 둠 (2026-12-25 사용자 결정): `com.tradegene.api_gateway.base` = `BaseEntity`, `com.tradegene.api_gateway.utils` = `CommonUtil`, `MapperUtil`
  - `BaseEntity`는 칸 이름과 역할이 starter와 같고, 채우는 방식만 다름 (ADR-002)
  - `CommonUtil`과 `MapperUtil`은 쓰는 메서드만 둠 (지금은 `isNullOrBlank`, `isNullOrZero`와 `copyProperties` 2개, 본문은 starter와 같음)
- 목록 조회에 쓰는 클래스도 starter와 같은 배치에 둠: `base` = `ScrollRequestDto`, `ScrollPagingResponseDto`(모양도 같음), `web` = `QueryString`, `QueryStringArgumentResolver`(해석 규칙과 오류 문구가 같고 WebFlux용)
- 강제 (ArchUnit): 네 공유 패키지(`exception`, `web`, `base`, `utils`)는 `commandservice`에 의존하지 않음 / 예외(Throwable 하위)는 `exception` 패키지에만 / `DomainException` 모양 = starter / `ErrorInfo` 모양 규칙 대상 패키지 = `exception`

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 오류 응답 `extraMessage`가 다른 MSA와 같은 꼴
- 공통 클래스의 자리·모양을 빌드가 확인함

### 감수할 것 (Negative)
- `DomainException(Throwable)`을 쓰면 원인 예외 문구가 `extraMessage`로 나감 (starter와 같음) → 내부 예외를 감쌀 때는 쓰지 않음 (리뷰로 확인)
- `extraMessage`가 `errorMessage`와 같은 문구를 되풀이하는 경우가 생김 (starter와 같음)

### 남은 위험 (Risks)
- `DomainException(Throwable)`·`DomainException(ERROR_9999)`로 만든 오류는 처리기가 로그 없이 예외 문구를 내보냄 (reviewer R-1). 문구 노출은 ADR-020으로 처리하지 못한 예외와 같아짐 → 로그 없음만 남음

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR19-001 | `DomainException(ERROR_0001, 칸)` | 400, `extraMessage` = `필수 입력 파라미터가 누락되었습니다. - 칸` | 통과 (`GatewayErrorResponseTest`, 로컬 12/16) |
| ADR19-002 | 없는 경로·405 | `extraMessage` = `1003`·`1009` 문구 | 통과 (404·405·415·400, `GatewayErrorResponseTest`, 로컬 12/16) |
| ADR19-003 | 예외 클래스를 `exception` 밖에 둠 / 공유 패키지가 `commandservice`를 앎 / `DomainException` 모양 다름 | 해당 ArchUnit 규칙 실패 | 통과 (`ArchitectureRuleSelfTest` 위반 고정 클래스, 옮기기 전 실제 소스에서도 실패 재현, 로컬 12/16). 전체 `gradlew.bat --offline build` 119건 실패 0 |

## 7. 다시 검토할 조건

- starter의 예외 클래스 모양이 바뀔 때

## 8. 참고 (References)

- starter `exception/DomainException.java` 1~34행, `exception/RestErrorHandler.java` 23~31·58~68행, `exception/ErrorDto.java`, `web/ApiResponse.java`
