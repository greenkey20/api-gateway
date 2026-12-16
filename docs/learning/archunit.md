# ArchUnit

## 1. 정의 (Definition)

- Java 바이트코드를 읽어 패키지·클래스 사이 의존 관계를 분석하고, 그 관계가 정한 규칙을 지키는지 JUnit 테스트로 검사하는 라이브러리
- 규칙은 "어떤 클래스들이(that) ~해야 한다(should)" 형태의 문장으로 씀 (`noClasses().that()...should()...`)
- 출처: ArchUnit 사용자 안내서 (https://www.archunit.org/userguide/html/000_Index.html)

## 2. 왜 생겼나 (Why It Exists)

- 계층 구조(예: domain이 infrastructure를 모름)는 문서에 적어 두어도 코드 리뷰에서 놓치기 쉬움
- 규칙을 테스트로 만들면 위반이 빌드 단계에서 실패로 드러남 → 리뷰어가 매번 눈으로 확인하지 않아도 됨

## 3. 작동 원리 (How It Works)

- `@AnalyzeClasses(packages = ...)`가 지정한 패키지의 컴파일된 클래스를 읽어 들임 (`ImportOption`으로 테스트 클래스 제외 가능)
- `@ArchTest`가 붙은 `ArchRule` 필드마다 JUnit 테스트 1건이 됨
- 규칙 대상(`that()`)에 해당하는 클래스를 고른 뒤, 각 클래스의 필드 타입·메서드 호출·상속 등 의존을 따라가 조건(`should()`)을 확인
- 위반이 있으면 `AssertionError`에 "Rule '...' was violated (N times)"와 위반 위치를 적어 실패
- 대상이 0건이면 기본값(`failOnEmptyShould = true`)으로 실패함 → 규칙이 아무것도 검사하지 않는 상태를 막음. `allowEmptyShould(true)`로 규칙별로 풀 수 있음

## 4. 이 프로젝트 적용 (Tradegene Application)

- 모듈 `CLAUDE.md` 7절의 패키지 뼈대·의존 방향을 강제 (ADR-015)
- 규칙을 기준 패키지를 인자로 받는 메서드로 만들어, 같은 규칙을 실제 소스와 테스트용 고정 클래스 양쪽에 씀
- 규칙 자체 테스트: 일부러 규칙을 어긴 고정 클래스에 규칙을 적용해 "was violated"로 실패하는지, 지킨 고정 클래스는 통과하는지 확인 → 규칙이 조용히 무력해지는 것을 잡음

## 5. 관련 코드 (Code Reference)

- 클래스: `src/test/java/com/tradegene/api_gateway/architecture/ArchitectureRules.java` (규칙 9개)
- 테스트: `ArchitectureTest` (실제 소스, `DoNotIncludeTests`), `ArchitectureRuleSelfTest` (고정 클래스로 위반·준수 확인)
- 고정 클래스: `src/test/java/com/tradegene/api_gateway/archfixture/**`, `src/test/java/jakarta/servlet/archfixture/FakeServletType.java`·`src/test/java/javax/servlet/archfixture/FakeJavaxServletType.java`·`src/test/java/org/apache/catalina/archfixture/FakeCatalinaType.java` (서블릿 의존 위반 재현용 가짜 형)
- 설정: `build.gradle` `testImplementation 'com.tngtech.archunit:archunit-junit5:1.5.1'`

## 6. 대안과 비교 (Alternatives and Trade-offs)

| 방법 | 장점 | 단점 |
|---|---|---|
| ArchUnit | 일반 JUnit 테스트로 돌아감, 규칙 표현이 자유로움 | 규칙이 잘못돼도 통과할 수 있음 → 자체 테스트 필요 |
| Gradle 멀티 모듈로 계층 분리 | 컴파일러가 의존을 막음 (가장 강함) | 모듈이 늘어 빌드·배포 구조가 기존 단일 모듈 관례와 달라짐 |
| 코드 리뷰만 | 도구 없음 | 사람마다 놓침 |

## 7. 실패 시나리오 (Failure Scenarios)

| 상황 | 증상 | 대응 |
|---|---|---|
| 빈 골격: 클래스가 없는 계층 (처음엔 `package-info.java`만 둔 패키지, 지금은 폴더 없음) | 대상 0건 → 규칙이 위반 없이 실패 (P2-1 첫 빌드에서 실제로 겪음) | 계층 규칙에만 `allowEmptyShould(true)` + 사유 주석, 자체 테스트로 규칙 동작 보증. 첫 실제 클래스가 생기면 걷음 |
| 대상 0건을 허용한 채 패키지 이름이 바뀜 | 규칙이 아무것도 검사하지 않는데 통과 | 자체 테스트가 "was violated" 문구까지 확인해 대상 0건 실패와 구분, 허용은 빈 골격 단계에만 |
| 규칙 대상 밖에 클래스를 둠 (예: `commandservice` 밖 `domain` 패키지) | 계층 규칙을 모두 빠져나감 (reviewer R-2) | "기준 패키지 바로 아래 또는 `commandservice` 아래에만" 규칙 추가 |
| 기준 패키지 바로 아래에 진입점이 아닌 클래스를 둠 | 위 규칙도 통과 (reviewer 2회차 N-1) | 루트 클래스는 `@SpringBootApplication`만 허용하는 규칙 추가. 준수 고정 클래스에 이 애노테이션을 붙이면 `@SpringBootTest` 컴포넌트 스캔에 빈으로 잡혀 → 자체 테스트는 위반 사례만, 준수는 실제 진입점으로 확인 |

## 8. 면접 설명 (Interview Explanation)

- "계층 구조를 문서로만 두면 지켜지지 않아서 ArchUnit으로 의존 규칙을 테스트로 만들었습니다. 규칙이 실제로 위반을 잡는지 확인하려고 일부러 규칙을 어긴 고정 클래스로 규칙 자체를 테스트했고, 빈 패키지에서는 대상이 0건이라 실패하는 기본 동작 때문에 그 단계에만 예외를 두고 이유를 주석과 결정 기록에 남겼습니다. 리뷰에서 규칙 대상 밖에 클래스를 두면 빠져나간다는 지적을 받아, 클래스를 둘 수 있는 위치 자체를 제한하는 규칙을 추가했습니다."

## 9. 관련 용어 (Related Terms)

- Hexagonal Architecture (포트·어댑터), 계층 의존 방향, `failOnEmptyShould`
