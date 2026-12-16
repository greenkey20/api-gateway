# ADR-015 패키지 의존 규칙과 ArchUnit 강제 범위

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-14 (D3), 2026-12-15 기록 |
| 결정자 | 사용자 |
| 관련 | #6 (P2-1, SKEL-010), PAT-012, 모듈 `CLAUDE.md` 7절, reviewer 1회차 R-2·R-3·R-4 |

## 1. 배경 (Context)

- `CLAUDE.md` 7절은 command 모듈 표준 뼈대와 의존 방향(adapter(web) → UseCase(ports/in) → application service → domain service → Reader/Store 포트(ports/out) → adapter)을 정하고 "domain은 infrastructure에 의존하지 않음"을 ArchUnit으로 강제한다고 적음
- 7절은 domain이 `application.dto`를 참조해도 되는지는 적지 않음
- 기존 참고 모듈 실태 (확인됨(소스))
  - risk_management: Reader 포트 입출력 DTO가 `application/dto`에 있고 domain service가 이를 import함 (`commandservice/application/ports/out/ContractQueryReader.java:10`, `commandservice/domain/service/ContractDomainService.java:5-6`)
  - bond_market_making_order: domain service가 `application.dto`와 `infrastructure.adapter.dto`까지 import함 (`commandservice/domain/service/BondMarketMakingOrderDomainService.java:3-5, 10-11`) → 뒤쪽은 7절 위반
- 규칙을 테스트로 강제하면 빌드를 막으므로 허용 범위를 먼저 정해야 했음

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성: 인계받는 개발자에게 익숙한 배치 (risk_management 관례)
- 운영 복잡성: 규칙이 너무 엄격하면 DTO를 domain/dto로 옮기는 추가 작업이 계속 생김
- 품질: domain → infrastructure 같은 명백한 역방향은 반드시 막음

## 3. 대안 (Alternatives)

### A. 기존 관례 수용 (domain → `application.dto` 허용)
- 장점: risk_management와 같은 배치, 포트 입출력 DTO를 `application/dto`에 둘 수 있음
- 단점: domain이 application 계층 일부(dto)를 앎

### B. 7절 문장 그대로 (domain은 `ports.out`·`domain/*`만)
- 장점: 계층 경계가 가장 깨끗함
- 단점: 포트 입출력 DTO를 `domain/dto`에 둬야 해 기존 모듈과 배치가 달라짐

### C. 최소 규칙 (domain → infrastructure만 금지)
- 장점: 제약이 가장 적음
- 단점: domain → application.service 같은 역방향도 통과

## 4. 결정 (Decision)

- A 채택 (2026-12-14 사용자 결정)
- 강제 규칙 (`src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java`)

| 규칙 | 내용 |
|---|---|
| domain → infrastructure 금지 | |
| domain → `application.service`·`application.ports.in` 금지 | `application.dto`·`application.ports.out`·`domain.*`은 허용 |
| application → infrastructure 금지 | 바깥과는 포트로만 연결 |
| web·gateway 어댑터 → `application.service` 직접 의존 금지 | UseCase(`ports.in`)로만 부름 |
| `commandservice` 아래 클래스는 7절 뼈대 16개 패키지에만 | |
| 기준 패키지 아래 클래스는 기준 패키지 바로 아래(진입점) 또는 `commandservice..`에만 | reviewer R-2 반영 (12/15). 뼈대 밖에 둔 클래스가 위 규칙을 빠져나가지 못하게 함. 12/16 ADR-019로 공유 패키지 `exception..`·`web..` 추가 허용 (두 패키지는 `commandservice`에 의존 금지) |
| 기준 패키지 바로 아래 클래스는 `@SpringBootApplication`만 | reviewer 2회차 N-1, 사용자 결정 (c) (12/15). 루트에 둔 컨트롤러·필터가 계층 규칙을 빠져나가지 못하게 함. 자체 테스트는 위반 사례만 둠 (준수 고정 클래스에 `@SpringBootApplication`을 붙이면 `@SpringBootTest` 컴포넌트 스캔에 빈으로 잡힘, 12/15 확인됨(실행)) → 준수는 실제 진입점이 본 테스트를 통과하는 것으로 확인 |
| `com.tradegene..` 중 이 모듈 밖 의존 금지 | starter 미사용 (ADR-004) |
| 서블릿 의존 금지 | `jakarta.servlet..`·`javax.servlet..`·`org.apache.catalina..`·`org.springframework.web.servlet..`·`org.springframework.boot.web.servlet..` |

- 규칙 자체 테스트: `ArchitectureRuleSelfTest`가 테스트용 위반 고정 클래스로 규칙마다 실패(`was violated`)를 확인하고, 준수 고정 클래스로 D3 허용 범위가 통과하는지 확인함 (루트 진입점 규칙은 위 표 사유로 위반 사례만)

### 강제하지 않는 범위 (reviewer R-4, 이번 결정에서 의도적으로 뺌)

- web·gateway 어댑터 → `domain..`·`adapter.database`·`adapter.proxy` 직접 의존
- 나가는 어댑터(database·proxy·messaging) → `application.service`·`application.ports.in` 의존
- (12/15 강제 규칙으로 옮김) 기준 패키지 바로 아래에 진입점이 아닌 클래스를 두는 것 → 위 표 "기준 패키지 바로 아래 클래스는 `@SpringBootApplication`만"
- 필요해지면 후속 작업에서 규칙 후보로 올림 (새 결정이면 이 ADR을 대체하는 ADR)

### 빈 골격 단계의 예외 (reviewer R-3)

- 아직 클래스가 없는 계층(domain·application·adapter)은 규칙 대상이 0건 → ArchUnit 기본값(`failOnEmptyShould`)으로 실패함. 처음엔 빈 패키지를 `package-info.java`로 두었으나 팀 관례에 없어 지움 (12/15) → 지금은 `commandservice` 폴더 자체가 없음
- 그래서 본 테스트(`ArchitectureTest`)의 계층·뼈대 규칙 5개에만 `allowEmptyShould(true)`를 둠. 진입점·실제 클래스가 있는 규칙 4개(위치 제한·루트 진입점·모듈 밖 의존·서블릿 의존)에는 두지 않음
- 걷는 시점: P4-1(API 목록 엔티티·저장소) 완료 조건에 넣음 (2026-12-15 사용자 결정). domain·application·adapter(database)에 첫 실제 클래스가 함께 생기는 작업이라서임. 그때도 비어 있는 패키지의 규칙은 사유를 적고 남김

## 5. 결과 (Consequences)

### 좋은 점 (Positive)
- 역방향 의존과 뼈대 밖 배치를 빌드 단계에서 막음
- 규칙 자체 테스트가 있어 규칙이 조용히 무력해지는 것을 잡음

### 감수할 것 (Negative)
- domain이 `application.dto`를 아는 구조를 허용함
- 빈 패키지 단계에서는 계층 규칙 5개가 실제 소스에서 검사할 대상이 없음 (자체 테스트로만 보증)

### 남은 위험 (Risks)
- `allowEmptyShould(true)`를 걷지 않고 두면, 나중에 패키지 이름 오타 등으로 대상이 0건이 돼도 신호가 없음 → P4-1에서 걷음
- 강제하지 않는 범위의 의존은 리뷰로만 걸러짐

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR15-001 | 실제 소스에 규칙 적용 | 위반 0건 | 확인됨(실행) 12/15 `./gradlew --offline clean build`, `ArchitectureTest` 8건 실패 0 → 루트 진입점 규칙 추가 뒤 12/15 `clean build` 9건 실패 0 (developer 실행, 결과 XML 메인 세션 재확인) → `commandservice` 폴더·`package-info.java` 삭제 뒤 12/15 메인 세션 `clean build` 9건 실패 0 (결과 XML 확인) |
| ADR15-002 | 임시 domain → infrastructure 의존 추가 | 해당 규칙 실패 | 확인됨(실행) 12/14 developer 실행, "domain은 infrastructure에 의존하지 않음 ... was violated (1 times)" 후 삭제·통과 |
| ADR15-003 | 임시 클래스를 `commandservice` 밖(`com.tradegene.api_gateway.domain.service`)에 추가 | "기준 패키지 바로 아래 또는 commandservice 아래에만" 실패 | 확인됨(실행) 12/15, 8건 중 1건 실패 → 삭제 뒤 통과 |
| ADR15-004 | 위반·준수 고정 클래스 | 위반 사례마다 `was violated`, 준수 사례 통과 | 확인됨(실행) 12/15 `ArchitectureRuleSelfTest` 18건 실패 0 → reviewer 2회차 N-1~N-3 사례 추가 뒤 12/15 22건 실패 0 (위반 14·준수 8) |
| ADR15-005 | 임시 애노테이션 없는 클래스를 기준 패키지 바로 아래(`src/main`)에 추가 | 루트 진입점 규칙 실패 | 확인됨(실행) 12/15 developer 실행, 9건 중 1건 실패 "... should be annotated with @SpringBootApplication ... was violated (1 times)" → 삭제 뒤 통과 |

## 7. 다시 검토할 조건

- reviewer가 같은 종류의 의존 문제를 두 번째 지적할 때 (강제하지 않는 범위를 규칙으로 올림)
- 포트 입출력 DTO를 domain에 두기로 관례가 바뀔 때

## 8. 참고 (References)

- 코드: `ArchitectureRules.java`·`ArchitectureTest.java`·`ArchitectureRuleSelfTest.java`, `src/test/java/com/tradegene/api_gateway/archfixture/**`
- ArchUnit 사용자 안내서 (https://www.archunit.org/userguide/html/000_Index.html) — `allowEmptyShould`, `failOnEmptyShould`
