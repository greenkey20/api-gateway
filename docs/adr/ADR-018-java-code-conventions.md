# ADR-018 게이트웨이 Java 작성 관례 — 기존 MSA 계층별 모양 채택 + ArchUnit 일부 강제

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-16 |
| 결정자 | 사용자 (C-8 계획 승인, D1·D2·D10·D12 선택) |
| 관련 | 이슈 #30 (C-8), PAT-030~045, ADR-004, ADR-015 (보완, 대체 아님), ADR-017, ADR-019 (보완) |

## 1. 배경 (Context)

- 확인됨(소스): P2-2에서 만든 게이트웨이 코드 7개 파일 중 5개 파일이 기존 MSA 작성 관례와 달랐음 (위반 16건)
  - DTO를 record로 씀
  - getter·생성자를 직접 작성
  - `LoggerFactory` 직접 선언
  - 오류 enum 모양이 starter `ErrorInfo`와 다름
  - import 배치
- 원인
  - lombok 의존이 없었음
  - ai-context에 계층별 클래스 모양 기준이 없었음 (패턴 카드는 계약·이름 위주)
  - 구현 지시에 "record 또는 클래스"처럼 선택을 열어 둠
- 확인됨(소스): 기준 모듈(`bond_market_making_order`·`risk_management`)과 starter의 관례 = `docs/ai-context/code-conventions.md`
  - DTO = lombok `@Data` 클래스
  - 주입 = `@RequiredArgsConstructor` + `private final`
  - logger = `@Slf4j`
  - 오류 enum = `ErrorInfo` 모양
- 사용자가 일일이 확인하지 않아도 관례에서 벗어나지 않게 하는 장치가 필요함

## 2. 결정 요인 (Decision Drivers)

- 인계받는 회사 개발자가 다른 모듈과 같은 모양으로 읽을 수 있어야 함
- 사람이 매번 잡지 않도록 기계로 확인할 수 있는 것은 테스트로 강제
- WebFlux·R2DBC·starter 미사용 때문에 그대로 쓸 수 없는 부분은 이유를 적고 바꿈

## 3. 대안 (Alternatives)

### A. 기준 모듈 관례 채택 + 기계로 확인할 수 있는 것은 ArchUnit (선택)
- 장점
  - 다른 모듈과 모양이 같음
  - 위반이 테스트 실패로 드러남
- 단점
  - lombok은 컴파일 뒤 남지 않아 ArchUnit으로 못 봄 → reviewer가 확인함
  - 규칙 코드가 늘어남

### B. 현대 Java 방식 유지 (record·정적 팩토리·직접 logger)
- 장점: 코드가 짧고 불변
- 단점: 팀 코드와 모양이 달라 인계·리뷰 비용이 늘어남. 사용자가 거절함

### C. 문서 관례만 두고 강제하지 않음
- 장점: 규칙 비용 없음
- 단점: P2-2처럼 같은 실수가 되풀이됨

## 4. 결정 (Decision)

- 관례 기준 = `docs/ai-context/code-conventions.md` (계층별 표, 근거 파일:줄)
- 사용자 결정 (12/16)
  - 서비스 빈 = application service(UseCase 구현체) `@Service`, domain service `@Component` (팀 규칙, 사용자 설명. 참고 모듈 BM domain service의 `@Service`는 작성자 실수)
  - 오류 enum·예외 = starter와 같은 이름 `ErrorInfo`·`DomainException`의 게이트웨이 전용 클래스 (starter 의존 없음). 위치·`DomainException` 모양·`extraMessage`는 ADR-019 (starter와 같게, 12/16 보완)
  - record = DTO·model 패키지 금지, 다른 클래스 안의 작은 중첩 값 묶음만 허용
  - 순서 = 규칙 추가 → 지금 코드에서 실패 확인 → P2-2 코드 수정
- 가벼운 결정 (추천대로)
  - HTTP 상태 칸 = `HttpStatus`
  - 1009 원래 상태 유지 = 전역 예외 처리 쪽 (enum 칸 없음)
  - `ErrorDto`는 setter 조립
  - `@Value` 필드 주입 금지
  - import 배치 = 기준 모듈
  - 테스트 이름 = 한글 메서드 + `@DisplayName`
- ArchUnit 1차 규칙
  - DTO·model record 금지
  - 필드 주입 금지
  - 서비스·어댑터 필드 final
  - 이름 접미사
  - 포트 = 인터페이스
  - `ErrorInfo` 모양
  - 요청·응답 DTO `@JsonNaming` (`ErrorDto` 금지)
  - 표준 출력·`java.util.logging` 금지
- reviewer 확인 항목: lombok 사용, 직접 getter, import 배치, 주석
- 절차: 계획에 "따라 쓸 기존 클래스(파일:줄)"를 적고 developer가 그 파일을 열어 따름 (agent·Skill 문구는 사용자 확인 뒤 반영)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 게이트웨이 클래스 모양이 다른 모듈과 같음
- 관례 위반 상당수가 로컬 테스트에서 실패로 드러남

### 감수할 것 (Negative)
- 이름 규칙은 새 보조 클래스가 생길 때마다 규칙 수정 요청이 생길 수 있음 (규칙 변경 = 승인 사항)
- 대상 클래스가 아직 없는 패키지 규칙은 `allowEmptyShould`로 신호가 없음 → P4-1에서 걷음 (ADR-015)
- ADR-015 결과 절의 "`allowEmptyShould` 계층·뼈대 규칙 5개" 중 domain 규칙 2개와 뼈대 규칙 1개는 대상 클래스가 생겨 걷음 → 남은 것은 application·inbound adapter 규칙 2개 (+ 이 ADR의 R3·R5·R10 snake_case)
- 서비스·어댑터 필드 final 규칙(R3)은 Spring Cloud Gateway 필터의 설정용 중첩 `Config` 클래스(setter 방식)와 부딪칠 수 있음 → P3 필터 설계 때 위치·예외를 정함

### 남은 위험 (Risks)
- lombok 사용 여부는 사람(reviewer) 확인에 기댐
- 2차 후보(서비스가 `ports.in` 구현, `Code` 모양, 웹 어댑터 반환 `Mono` 등)는 아직 강제하지 않음

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| C8-4 | 새 규칙마다 위반 고정 클래스 | `was violated` | 통과 (`ArchitectureRuleSelfTest` 50건: 위반 33·준수 17, 로컬 12/16) |
| C8-4 | P2-2 수정 전 실제 소스 | record·`ErrorInfo` 모양 규칙 실패 | 확인 (record 규칙 `ApiResponse`·`ErrorDto` 2건 위반, `ErrorInfo` 규칙 대상 0건 실패, 로컬 12/16) |
| C8-4 | P2-2 수정 뒤 실제 소스 | 위반 0 | 통과 (`ArchitectureTest` 18건, 로컬 12/16) |
| C8-5 | lombok 추가 뒤 offline 빌드 | 성공 | 통과 (`gradlew.bat --offline build`, 테스트 106건 실패 0, 로컬 12/16) |
| C8-2 | 게이트웨이 컴파일 결과와 starter jar(`tradegene-starter-1.0.0-plain.jar`) 클래스 모양 비교 (`javap -p`, 상수 이름·패키지 제외) | `ErrorInfo`·`ApiResponse`·`ErrorDto` 같음, `DomainException`은 정한 차이만 | 확인 (`ErrorInfo`·`ApiResponse`·`ErrorDto` 칸·생성자·메서드 같음. `DomainException`은 starter의 빈 생성자·`(Throwable)` 생성자가 없고 `extraMessage` 칸·getter가 더 있음, 로컬 12/16) → ADR-019로 `DomainException`도 starter와 같게 고침 (`domainExceptionMustHaveStarterShape` 통과, 로컬 12/16) |

## 7. 다시 검토할 조건

- 기준 모듈 관례가 바뀌거나 팀이 포매터·정적 검사 도구를 도입할 때
- 이름 규칙 예외 요청이 잦아질 때 (규칙 범위를 다시 봄)

## 8. 참고 (References)

- 관례 문서: `docs/ai-context/code-conventions.md`, `docs/ai-context/patterns.md` PAT-030~045
- 규칙: `src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java`
- ADR-017 7절의 `domain/code/GatewayErrorCode.java`는 `domain/code/ErrorInfo.java`, `domain/model/GatewayException.java`는 `domain/model/DomainException.java`로 이름이 바뀜 (동작은 같음) → 12/16 ADR-019로 둘 다 `exception` 패키지로 옮김
