# R2DBC

## 1. 정의 (Definition)

- 관계형 DB를 논블로킹으로 쓰기 위한 접근 표준. SQL을 보낸 뒤 응답을 기다리는 동안 스레드를 붙잡지 않음
- Spring Data R2DBC = 그 위에서 저장소 인터페이스와 객체 매핑을 주는 라이브러리. JPA가 아니라서 영속성 컨텍스트, 변경 감지, 지연 로딩이 없음
- 출처: R2DBC 명세 (https://r2dbc.io), Spring Data R2DBC 문서

## 2. 왜 생겼나 (Why It Exists)

- JDBC는 SQL 한 번에 스레드 하나가 응답이 올 때까지 멈춤. WebFlux의 이벤트 루프에서 부르면 그 스레드가 맡은 다른 요청도 같이 멈춤

## 3. 작동 원리 (How It Works)

- 저장소 메서드가 값 대신 `Mono`(0~1건)·`Flux`(여러 건)를 돌려줌. 구독할 때 SQL이 나감
- 연결 풀에서 연결을 얻고 → SQL을 보내고 → 결과가 오면 이어서 처리하고 → 연결을 돌려줌
- `save()`는 `@Id` 칸이 비었으면 INSERT, 있으면 UPDATE. 조회한 객체를 고치기만 해서는 저장되지 않음 (변경 감지 없음)

## 4. 이 프로젝트 적용 (Tradegene Application)

- 게이트웨이 표(`tagw.apis`)를 읽고 쓰는 데 씀 (ADR-002). 지금은 이 저장소를 부르는 요청이 없음
- 접속 주소는 기존 서비스와 같은 `DB_URL`(JDBC 형식)에서 호스트, 포트, DB 이름만 꺼내 씀
- 연결은 처음 쓸 때 맺음 → DB가 멈춰 있어도 게이트웨이는 기동함
- 제한을 설정에 적음: 최대 연결 5개, 연결을 얻는 시간 3초, 접속 3초, SQL 한 문장 5초

## 5. 관련 코드 (Code Reference)

- 설정: `DatabaseConfig` (`ConnectionPool` 빈), `application.properties`의 `gateway.database.*`
- 매핑: `domain/model/Api` (`@Table(schema = "tagw", name = "apis")`, 등록 때만 저장하는 칸은 `@InsertOnlyProperty`)
- 저장소: `ApiReader`·`ApiStore` 포트 → `ApiReaderImpl`·`ApiStoreImpl` → `ApiRepository`
- 테스트: `ApiStoreTest`(실제 PostgreSQL), `DatabaseConfigTest`, `DatabaseUnavailableTest`

## 6. 대안과 비교 (Alternatives and Trade-offs)

| 방법 | 장점 | 단점 |
|---|---|---|
| R2DBC | DB를 기다리는 동안 스레드를 쓰지 않음 | JPA 기능 없음, 저장소에 선례 없음 |
| JDBC를 `boundedElastic`에 격리 | 익숙한 SQL과 드라이버 | 호출마다 격리해야 하고 하나만 빠뜨려도 이벤트 루프가 멈춤 |

- 비교 전체와 선택 이유 = ADR-002

## 7. 실패 시나리오 (Failure Scenarios)

| 상황 | 증상 | 대응 |
|---|---|---|
| 연결을 얻는 제한 시간을 정하지 않음 | 풀이 차면 요청이 끝없이 기다림 | `maxAcquireTime` 3초 |
| 풀이 연결 얻기를 다시 시도함 | 제한 시간을 시도마다 따로 재어 설정의 2배가 걸림 | 시도 횟수로 나눠 합이 설정 값을 넘지 않게 함 |
| DB가 다시 시작돼 쉬고 있던 연결이 한꺼번에 끊김 | 2~3개면 첫 호출, 5개면 처음 두 번이 실패하고 그 뒤 복구됨 (12/25 WSL에서 잼) | 부르는 쪽이 조회 실패를 견디게 함 (P4-2, P4-4) |
| SQL을 보낸 뒤 DB나 네트워크가 멎음 | SQL 제한 시간은 DB가 중단하는 방식이라 끊지 못함 | 저장소를 부르는 쪽에서 전체 제한 시간을 걺 (P4-2, P4-4에서 함) |
| 접속은 받고 응답하지 않는 DB | 접속 제한만으로는 풀의 자리가 계속 묶임 | 로그인까지의 시간도 제한 (`maxCreateConnectionTime`). 드라이버가 소켓을 바로 닫지는 않음 |
| 없는 번호로 `save()` | 오류 없이 아무 행도 바뀌지 않음 | 먼저 조회함 (`ApiStore` 주석) |
| SQL 오류 문구를 응답에 그대로 넣음 | SQL 문장이 밖으로 나감 | 관리 API를 만들 때 고정 문구로 바꿈 (P4-2) |
| 리눅스에서 드라이버가 로그인할 때 난수를 읽음 | BlockHound가 검출해 테스트 실패 | 그 메서드 1개만 검출에서 뺌 (`blockhound.md`) |

## 8. 면접 설명 (Interview Explanation)

- 게이트웨이가 WebFlux라 이벤트 루프에서 JDBC를 부르면 한 번의 DB 대기가 다른 요청까지 늦춥니다. 그래서 R2DBC를 골랐습니다. 대신 JPA의 변경 감지나 지연 로딩이 없어 감사 칸을 저장소에서 직접 채우고, 풀과 SQL의 제한 시간을 모두 명시했습니다. H2가 아니라 개발 DB와 같은 버전의 PostgreSQL을 테스트 중에 띄워, 중복 방지 인덱스와 제한 시간까지 실제 DB로 확인했습니다.

## 9. 관련 용어 (Related Terms)

- R2DBC, Spring Data R2DBC, Connection Pool, Testcontainers, BlockHound (`docs/glossary.md`)
