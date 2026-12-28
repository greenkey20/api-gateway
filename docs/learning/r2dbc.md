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

### 누가 언제 저장했는지 적는 방법 (Auditing)

- 엔티티가 상속하는 `BaseEntity`의 칸에 `@CreatedBy`, `@CreatedDate`, `@LastModifiedBy`, `@LastModifiedDate`를 붙이면 `save()`가 저장 직전에 채움
- 로그인 아이디(`employeeNumber`)는 어디서 오나
  - 기존 서비스: 요청 헤더 `employee_number` → `WorkContext` (스레드에 묶인 값) → `BaseEntity`
  - 게이트웨이: 검증한 신원 → Reactor Context의 `RequestAttributes.EMPLOYEE_NUMBER` → `AuditConfig` → `BaseEntity`. 신원을 Context에 넣는 것은 관리 API의 인증 필터(`AdminAuthenticationFilter`)
  - 값은 둘 다 `users.user_defined_field`
- 시각은 한국 시각. 기존 서비스는 Hibernate가 DB에 넣을 때 한국 시각으로 바꾸지만, R2DBC에는 그런 설정이 없어 `AuditConfig`가 직접 만듦
- 값이 바뀌지 않았어도 `save()`를 부르면 UPDATE가 나가고 수정자와 수정 시각이 바뀜
- `@InsertOnlyProperty`: 등록할 때만 저장하고 UPDATE 문에서 빼는 표시 (Spring Data의 애너테이션이고 starter에는 없음). R2DBC는 변경 감지가 없어 수정할 때 모든 칸을 UPDATE에 넣음. 이 표시가 없으면 조회하지 않고 만든 객체를 저장할 때 등록자와 등록 시각이 지워짐

### 트랜잭션

- `Mono`를 돌려주는 메서드에 `@Transactional`을 붙이면 `R2dbcTransactionManager`가 연결을 스레드가 아니라 Reactor Context에 묶음 → 처리 도중 스레드가 바뀌어도 같은 연결로 SQL이 나감
- 오류 신호가 나면 되돌리고, 끝까지 성공하면 커밋한 뒤에 부른 쪽이 결과를 받음. 그래서 "커밋 뒤에 할 일"은 메서드 안이 아니라 부른 쪽에 둠
- `LOCK TABLE … IN SHARE ROW EXCLUSIVE MODE`: 같은 잠금과 다른 저장을 막고 조회는 막지 않음. 커밋하거나 되돌릴 때 풀림. 종류를 적지 않으면 조회까지 막는 `ACCESS EXCLUSIVE`가 됨

## 4. 이 프로젝트 적용 (Tradegene Application)

- 게이트웨이 표(`tagw.apis`)를 읽고 쓰는 데 씀 (ADR-002). 읽기는 라우트 적재와 관리 API가, 저장은 관리 API가 씀
- 관리 API는 표를 잠근 뒤에 조회하고 검사하고 저장함. 잠그지 않으면 겹쳐 온 두 요청이 서로의 저장을 보지 못하고 함께 통과할 수 있음 (`ApiManagementTest`는 두 요청이 잠금을 기다리는 것까지 확인하므로, 잠금을 빼면 겹친 요청 5건이 실패함)
- 접속 주소는 기존 서비스와 같은 `DB_URL`(JDBC 형식)에서 호스트, 포트, DB 이름만 꺼내 씀
- 연결은 처음 쓸 때 맺음 → DB가 멈춰 있어도 게이트웨이는 기동함
- 제한을 설정에 적음: 최대 연결 5개, 연결을 얻는 시간 3초, 접속 3초, SQL 한 문장 5초

## 5. 관련 코드 (Code Reference)

- 설정: `DatabaseConfig` (`ConnectionPool` 빈), `application.properties`의 `gateway.database.*`
- 매핑: `domain/model/Api` (`@Table(schema = "tagw", name = "apis")`), 상속하는 `base/BaseEntity`
- 등록/수정 기록 칸: `AuditConfig` (`@EnableR2dbcAuditing`, `ReactiveAuditorAware`, `DateTimeProvider`)
- 저장소: `ApiReader`·`ApiStore` 포트 → `ApiReaderImpl`·`ApiStoreImpl` → `ApiRepository`
- 목록 조회: `ApiQueryReader` 포트 → `ApiQueryReaderImpl` (`R2dbcEntityTemplate`과 `Criteria`로 조건을 붙이고 `page_size + 1`건을 읽음)
- 트랜잭션과 잠금: `ApiService`(`@Transactional`) → `ApiDomainService` → `ApiStore.lock()` → `ApiRepository.lock()`
- 전체 제한 시간과 커밋 뒤 반영: `ApiController._saveAndReload` (`gateway.admin.timeout`)
- 테스트: `ApiScrollTest`(목록 조회의 순서, 이어 읽기, 조건), `ApiTransactionTest`(되돌림, 커밋 시점, 잠금), `ApiManagementTest`(겹친 요청), `ApiControllerTimeoutTest`(DB가 멎음), `ApiControllerLockTimeoutTest`(잠금을 기다리다 제한 시간을 넘김), `ApiStoreTest`(실제 PostgreSQL), `ApiStoreConcurrencyTest`(저장이 겹칠 때), `DatabaseConfigTest`, `DatabaseUnavailableTest`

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
| DB가 다시 시작돼 쉬고 있던 연결이 한꺼번에 끊김 | 2~3개면 첫 호출, 5개면 처음 두 번이 실패하고 그 뒤 복구됨 (12/25 WSL에서 잼) | 라우트 적재는 5초마다 다시 함. 관리 API는 `9999`로 답하고 부르는 쪽이 저장됐는지 확인한 뒤 다시 보냄 |
| SQL을 보낸 뒤 DB나 네트워크가 멎음 | SQL 제한 시간은 DB가 중단하는 방식이라 끊지 못함 | 저장소를 부르는 쪽에서 전체 제한 시간을 걺: 라우트 적재 10초, 관리 API 20초. 관리 API는 트랜잭션 바깥인 컨트롤러에 둠. 안에 두면 멎은 DB에 되돌리기를 보내고 그 답을 또 기다림. 시간을 넘기면 저장됐는지 알 수 없음 |
| 조회 결과를 `.as(DTO.class)`로 바로 받음 | 첫 조회 때 이벤트 루프에서 DTO의 클래스 파일을 읽어 블로킹이 검출됨 | 엔티티로 읽은 뒤 `MapperUtil`로 옮김 (`ApiQueryReaderImpl`) |
| `Criteria`의 `like`에 입력값을 그대로 넣음 | `%`와 `_`가 아무 글자나 뜻하게 되어 엉뚱한 행이 나옴 | 역슬래시를 붙여 글자로 바꿈 |
| 접속은 받고 응답하지 않는 DB | 답 없는 접속이 풀의 자리를 차지한 채 남음. 5자리가 다 차면 DB를 쓰는 기능이 실패함 | 접속을 도중에 포기하게 하면(`maxCreateConnectionTime`) 드라이버가 소켓을 닫지 않아 다시 할 때마다 연결이 쌓임 → 포기하지 않고 최대 5개로 막음. keepalive를 켬 (ADR-040, `DatabaseStallTest`) |
| 없는 번호로 `save()` | 오류 없이 아무 행도 바뀌지 않음 | 먼저 조회함 (`ApiStore` 주석) |
| 로그인 아이디를 읽는 코드가 빈 `Mono`를 돌려줌 | 오류 없이 등록자와 수정자가 빠진 채 저장됨 | 빈 값이면 `0001` 오류를 돌려줌 (`AuditConfig`) |
| SQL을 직접 써서 저장함 (`DatabaseClient`, `@Query`) | 등록/수정 기록 칸이 채워지지 않음 | 저장은 `save()`로만 함 |
| SQL 오류 문구가 응답에 그대로 나감 | `9999`의 `extraMessage`에 예외 원문이 들어감 | 기존 서비스와 같아 바꾸지 않음 (ADR-020) |
| 조회한 뒤에 표를 잠금 | 잠그기 전에 저장된 행을 보지 못해 겹치는 행이 저장됨 | 잠금을 첫 조회보다 먼저 함 (`ApiDomainServiceTest`가 순서를 확인) |
| 앞의 트랜잭션이 잠금을 쥐고 끝나지 않음 | 뒤의 저장이 기다림 | SQL 제한 시간 5초 뒤 오류이고 저장되지 않음 |
| 리눅스에서 드라이버가 로그인할 때 난수를 읽음 | BlockHound가 검출해 테스트 실패 | 그 메서드 1개만 검출에서 뺌 (`blockhound.md`) |

## 8. 면접 설명 (Interview Explanation)

- 게이트웨이가 WebFlux라 이벤트 루프에서 JDBC를 부르면 한 번의 DB 대기가 다른 요청까지 늦춥니다. 그래서 R2DBC를 골랐습니다. 대신 JPA의 변경 감지나 지연 로딩이 없어 등록자와 수정자는 Spring Data의 Auditing 기능으로 Reactor Context에서 읽어 채우고, 풀과 SQL의 제한 시간을 모두 명시했습니다. H2가 아니라 개발 DB와 같은 버전의 PostgreSQL을 테스트 중에 띄워, 중복 방지 인덱스와 제한 시간까지 실제 DB로 확인했습니다.

## 9. 관련 용어 (Related Terms)

- R2DBC, Spring Data R2DBC, Auditing, Connection Pool, Testcontainers, BlockHound (`docs/glossary.md`)
