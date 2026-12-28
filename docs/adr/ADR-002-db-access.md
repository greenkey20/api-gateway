# ADR-002 게이트웨이 PostgreSQL 접근 방식 — R2DBC

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-14 |
| 결정자 | 사용자 |
| 관련 | 이슈 #2 (P1-1), ADR-001 "남은 위험" DB 항목, ai-context PAT-011·014·015·016·027, open-questions Q8·Q9·Q20·Q21·Q24 |

## 1. 배경 (Context)

- 정책(API 목록·역할별 API 권한·사용량 제한 등)을 재배포 없이 관리 API·관리 화면에서 바꾸는 것이 목표 → 원천 = PostgreSQL (모듈 `CLAUDE.md` 1·7절, 결정됨)
- 게이트웨이는 WebFlux (ADR-001) → 이벤트 루프 스레드 소수가 모든 요청을 처리. 한 스레드가 DB 응답을 기다리며 멈추면 다른 API까지 멈춤 (모듈 `CLAUDE.md` 7절 블로킹 금지)
- 저장소 관례 JPA·JDBC는 블로킹 → 그대로 쓸 수 없음. 저장소·트랜잭션 경계·연결 풀을 이 결정 전에 정하지 않기로 함 (모듈 `CLAUDE.md` 5절)
- 이 결정이 늦어지면 P1-2(표·DDL 초안) → DDL 적용(사용자) → P4-1 이후가 밀림 (노션 WBS)

### 1-1. 저장소의 기존 DB 사용 방식

- 확인됨(소스): DB를 쓰는 참고 모듈 `bond_market_making_order`·`risk_management` 둘 다 MVC + starter + JPA(Hibernate). HikariCP는 직접 선언이 아니라 `spring-boot-starter-data-jpa`를 통해 들어오는 기본 풀 (전이 의존 = 가정, Boot 기본 구성 기준)
  - PostgreSQL JDBC 드라이버 `runtimeOnly` (bond `build.gradle:50`, risk `build.gradle:52`)
  - 접속 = `spring.datasource.url/username/password` = `${DB_URL}`·`${DB_USER}`·`${DB_PASSWORD}`, 드라이버 `org.postgresql.Driver` → `DB_URL`은 JDBC URL 형식 (bond `application-dev.properties:4~7`, risk `:3~6`)
  - Hikari 설정 키 없음 (확인됨(소스)) → 기본값으로 동작한다는 것과 그 값은 Hikari 문서 기준 (가정)
  - `hibernate.jdbc.time_zone=Asia/Seoul`, `open-in-view=false` (bond `:10·11`, risk `:8·9`)
  - 트랜잭션 = application service의 `@Transactional`, 조회 `readOnly` (PAT-014와 일치, bond `BondMarketMakingOrderService.java`)
  - 트랜잭션 메서드 안에서 Feign 사용자 조회·Kafka 발행 (bond `BondMarketMakingOrderService.java:61·94·100`)
  - 동시 수정 보호(`@Version`·`@Lock`) 없음, 실제 DB를 쓰는 테스트 선례 없음
- 확인됨(소스): WebFlux 모듈 `algorithm_matching_engine`·`exture`는 DB를 쓰지 않음 (두 모듈 `build.gradle`에 JPA·JDBC·R2DBC·PostgreSQL 드라이버 없음, 소스·설정에 `datasource`·`Repository`·`DatabaseClient` 등 0건, `algorithm_matching_engine/build.gradle:3` 주석 "DB · Redis 를 쓰지 않아")
- → **WebFlux + DB는 게이트웨이가 저장소 첫 사례**. 아래 A·B 어느 쪽도 저장소 선례 없음
- 확인됨(소스): 현재 `api_gateway`는 `build.gradle`·소스 없음 (P2-1 골격 전)

### 1-2. 정책 메모리 적재 구조가 이 결정에 주는 영향

- 결정됨 (모듈 `CLAUDE.md` 7절): 원천 = DB, 변경 신호 = Redis Pub/Sub, 신호 유실 대비 주기적 재적재
- 제안: 게이트웨이 필터는 인스턴스 메모리의 불변 정책 스냅샷만 읽음 → **게이트웨이 요청 경로의 DB 호출 = 0회**
- DB를 쓰는 곳 = ① 기동 시 첫 적재 ② 주기 재적재 ③ 신호 수신 뒤 재적재 ④ 관리 API (register·modify·cancel·scroll)
- 추론: DB 호출 빈도가 낮아 처리량·지연에서 A·B 차이는 사실상 없음. 그러나 ④는 Netty 이벤트 루프에서 시작되고 ③은 reactive 스레드 콜백에서 시작됨 → B에서 격리를 빠뜨리면 그 스레드에서 블로킹이 일어남 (올바르게 격리하면 B도 이벤트 루프에서 DB 작업을 하지 않음)
- → 판단 기준이 "성능"에서 **실수 여지(격리 누락)·트랜잭션 모델 일관성·장애 동작의 명시성**으로 옮겨 감

## 2. 결정 요인 (Decision Drivers)

- 블로킹 격리: 이벤트 루프 블로킹 금지 규칙을 구조로 지킬 수 있는지 (모듈 `CLAUDE.md` 7절)
- 트랜잭션 일관성: 관리 API 쓰기·재적재 읽기에서 트랜잭션 경계를 어디에 어떻게 두는지 (PAT-014)
- 기존 시스템 호환성: 드라이버·`DB_URL`·연결 풀 관례 (PAT-027)
- 장애 대응: DB 불가·지연·풀 고갈 때의 동작 (fail closed, 모듈 `CLAUDE.md` 2·3절)
- 개발 일정·학습 비용: 1/8까지, 1인

## 3. 대안 (Alternatives)

| 기준 | A. R2DBC (Spring Data R2DBC + `r2dbc-postgresql` + `r2dbc-pool`) | B. JDBC(HikariCP) + Spring JDBC(`JdbcClient`), `Schedulers.boundedElastic()` 격리 |
|---|---|---|
| 기존 패턴 일치 | 낮음. 저장소 사용처 0. `DB_URL`(JDBC 형식)에서 R2DBC 접속 값을 얻는 방식을 새로 정해야 함 (미결 U2) | 중간. 드라이버·`spring.datasource.*`·`DB_URL`·Hikari를 그대로 씀. JPA 엔티티·`BaseEntity`·starter `JPAQueryFactory`는 B에서도 못 씀 (ADR-004, PAT-015·025) |
| 블로킹 격리 | 격리할 대상 없음. 드라이버가 논블로킹 (가정 — 드라이버·풀 내부에서 BlockHound 검출이 없는지는 모름 → ADR2-001) | DB 호출마다 `Mono.fromCallable(...).subscribeOn(boundedElastic())` 필요. 하나만 빠뜨려도 이벤트 루프가 멈춤. BlockHound는 테스트에서 실행된 경로만 잡음 (Q20) |
| 트랜잭션 | `R2dbcTransactionManager` + `TransactionalOperator` 또는 `Mono` 반환 메서드의 `@Transactional`. 트랜잭션 문맥이 Reactor Context로 흐름 → 스레드가 바뀌어도 유지. `Mono`를 돌려주는 메서드의 `@Transactional`은 오류면 되돌리고, 부른 쪽이 결과를 받았을 때는 이미 커밋돼 있음 (`ApiTransactionTest`) | 트랜잭션이 스레드에 묶임 → 트랜잭션 하나를 `Callable` 하나 안에서 끝내야 함. application service에서 `TransactionTemplate` + `subscribeOn(boundedElastic())`으로 경계를 구성할 수 있음 → PAT-014 위치는 지킬 수 있으나 블로킹 코드·격리 코드가 application 계층에 들어옴 (추론). `Mono` 반환 메서드의 `@Transactional`은 reactive 트랜잭션 매니저가 없어 쓸 수 없음 (가정) |
| 감사 칸 작성자 | 검증된 로그인 아이디를 입력값이나 Reactor Context로 넘겨 채움. Spring Data R2DBC에는 Reactor용 `ReactiveAuditorAware`가 있음 (4절에서 이것으로 정함) | 입력값으로 명시적으로 채움. `AuditorAware`는 스레드 문맥 전제 → 쓰지 않음 (스레드용만 해당하고, A의 `ReactiveAuditorAware`는 아님) |
| keyset `scroll` (PAT-011) | `DatabaseClient`·`R2dbcEntityTemplate`로 `where key > ? order by key limit n+1` | `JdbcClient` SQL로 같음 |
| 구현 복잡도 | 학습 부담. 연관 매핑·지연 로딩 없음 (표가 작고 단순해 영향 작음, 추론). 스택 추적 읽기 어려움 | SQL은 익숙함. 대신 앱 안에 동시성 모델이 둘 (reactive + 스레드 풀) → 경계 규칙·리뷰 부담 |
| 기동 시 DB 불가 | 풀이 늦게 연결 → DB 없이도 앱이 뜸. fail closed(첫 적재 성공 전 readiness DOWN)를 직접 구현해야 함 | Hikari 기본 `initializationFailTimeout`이면 기동 실패 → crash loop (가정, Hikari 문서 기준) |
| 풀 고갈 | 연결 대기가 큐에 쌓임. 기본 `maxSize` = 10 (풀 크기는 유한), 기본 `maxAcquireTime` = 0(획득 제한 없음) → `maxAcquireTime`을 명시하지 않으면 연결을 끝없이 기다릴 수 있음 (가정 — r2dbc-pool `ConnectionPoolConfiguration` 기본값, Codex 검토 판정 "맞음", 이 환경에서 미확인) | `connectionTimeout`(기본 30초, 가정) 동안 `boundedElastic` 스레드가 멈춤 → 스레드 상한(기본 CPU×10, 가정)에 닿으면 관리 API·재적재가 함께 밀림 |
| DB 지연 | `timeout()` 연산자로 응답 대기를 끊음, 기다리는 동안 스레드를 쓰지 않음. 취소 때 서버 쿼리가 끝나는지·연결이 풀로 돌아오는지는 드라이버에 달림 (모름) → 서버 쪽 `statement_timeout`도 걺 | `timeout()`은 응답 대기만 끊음. 실행 중인 동기 JDBC 호출·서버 쿼리가 계속될 수 있고 실제 중단 여부는 드라이버·DB·취소 방식에 달림 (가정) → `queryTimeout`·`statement_timeout`을 따로 걸어야 함 |
| 인스턴스 여러 대 | 연결 수 = 복제 수 × `maxSize` | 연결 수 = 복제 수 × `maximumPoolSize` |
| BlockHound 테스트 | 예외 1개만 두고 씀 (4절 표 "BlockHound 예외"). 드라이버의 로그인 처리가 난수를 읽을 때 검출됨 | `boundedElastic`은 블로킹 허용 스레드 → 격리를 빠뜨린 호출만 검출. **양쪽 모두 테스트에서 실행된 경로만 검사** (Q20) |
| 로컬 테스트 DB | Testcontainers PostgreSQL (H2 R2DBC는 SQL·형식 차이로 비권장) | Testcontainers PostgreSQL |
| 버전 관리 (Boot 3.5.16) | Boot BOM이 `spring-boot-starter-data-r2dbc`·`r2dbc-postgresql`·`r2dbc-pool` 버전 관리 (가정, 의존성 해석 뒤 확인) | Boot BOM이 HikariCP·`spring-jdbc`·PostgreSQL JDBC 관리 (가정. 참고 모듈이 버전 없이 씀 = 확인됨(소스)) |

### 기각·제외한 대안

- C. Hibernate Reactive: JPA 습관을 유지하는 reactive 구현. 의존·학습 비용에 비해 이점이 작음 (추론). 요청 범위(A·B 비교) 밖이라 상세 비교 안 함
- D. DB 없이 설정 파일(`application.yml`)에 정책: 정책 변경 = 재배포 → 목표(재배포 없이 반영)와 맞지 않음
- E. Redis만 원천: 원천 데이터 유실 위험, 원천 = DB 결정(모듈 `CLAUDE.md` 7절)과 충돌
- 마이그레이션 도구(Flyway·`spring.sql.init`): A·B 모두 쓰지 않음. DDL은 사용자가 작성·실행 (모듈 `CLAUDE.md` 2절, `persistence.md`)

## 4. 결정 (Decision)

- 게이트웨이 PostgreSQL 접근 = **A. R2DBC** (Spring Data R2DBC + `r2dbc-postgresql` + `r2dbc-pool`)
  - `spring-boot-starter-jdbc`·`spring-boot-starter-data-jpa`는 넣지 않음
  - `spring-jdbc`는 `spring-data-r2dbc`가 필수로 끌어와 클래스패스에 있음. JDBC 드라이버와 HikariCP가 없고 `DataSource` 빈도 만들지 않으므로 JDBC 접속은 생기지 않음
- 선택 이유
  1. 관리 API·신호 재적재의 DB 경로가 이벤트 루프·reactive 콜백에서 시작됨 → B는 DB 호출마다 격리를 사람이 붙여야 하고, 하나를 빠뜨리면 그 경로가 블로킹됨 (실수 여지). 올바르게 격리한 B는 이벤트 루프를 막지 않음. 모듈 `CLAUDE.md` 7절의 `boundedElastic` 격리는 "불가피할 때"의 예외 규정이고, 대안이 있으므로 예외를 쓰지 않음
  2. 트랜잭션 모델이 하나 (`Mono` 체인 + Reactor Context) → application service에 트랜잭션 경계(PAT-014)를 두면서 블로킹·격리 코드가 그 계층에 들어오지 않음. B도 같은 위치에 둘 수 있으나 격리 코드가 함께 들어옴 (추론)
  3. B의 장점인 "기존 관례 일치"는 드라이버·URL 수준에 그침 (1-1절). JPA·`BaseEntity`·Querydsl은 B에서도 못 씀
- 근거에서 뺀 것 (Codex 검토 반영): "BlockHound 엄격 운영" — 양쪽 모두 테스트에서 실행된 경로만 검사하므로 A만의 검증상 장점으로 쓰지 않음
- 설계 방향 (구현 = P2·P4, 세부 값은 미결 항목에 따름)
  - 의존 방향 (모듈 `CLAUDE.md` 7절): `adapter/web` → `ports/in` UseCase → `application/service`(트랜잭션 경계, `@Transactional`) → `domain/service` → `ports/out` Reader/Store(`Mono`·`Flux` 반환) ← `infrastructure/adapter/database`(구현, `DatabaseClient`·`R2dbcEntityTemplate`)
  - 게이트웨이 필터(`infrastructure/adapter/gateway`)는 정책 스냅샷 holder만 의존, DB 포트에 의존하지 않음 [제안 — ArchUnit 규칙 후보]
  - 정책 재적재 = `REPEATABLE READ` 읽기 전용 트랜잭션 하나로 정책 표 전체를 읽고, 검증한 뒤 스냅샷을 원자적으로 교체 (`AtomicReference`). 일부만 읽히거나 검증 실패면 교체하지 않음 [제안]
    - PostgreSQL 기본 `READ COMMITTED`는 SELECT마다 스냅샷이 달라 여러 표가 다른 시점으로 섞일 수 있음 (Codex 검토 지적, PostgreSQL 문서 "Transaction Isolation" 기준 = 가정) → 트랜잭션 전체가 한 스냅샷을 보는 `REPEATABLE READ`를 씀
    - 재적재가 겹쳐 오래된 적재가 새 스냅샷을 덮지 않게 재적재를 직렬화하거나 세대 번호로 비교 [제안, 세부 = U12]
  - 관리 API 쓰기 = 트랜잭션 커밋 **뒤** Redis 신호 발행 (참고 모듈처럼 트랜잭션 안에서 외부 호출·발행하지 않음). 발행 실패 또는 커밋 뒤·발행 전 프로세스 종료 → 신호 없음, 주기 재적재가 보완 (최대 반영 지연 = 재적재 주기) [제안]
  - 연결 풀 종료: 앱 종료 때 풀을 닫아 연결을 반환 [제안, ADR2-016]
  - 등록/수정 기록 칸 4개 = 엔티티가 상속하는 `BaseEntity`에 두고, 저장 직전에 Spring Data의 Auditing 기능이 채움. 검증된 로그인 아이디(`employeeNumber`)는 Reactor Context에서 읽고, 없으면 `0001`로 거절 (`"unknown"` 저장 안 함, PAT-015, REG-007). 시각은 한국 시각, 마이크로초까지 (2026-12-25 사용자 결정)
    - 시각의 선택지: 한국 시각 (추천, 선택) / UTC (P1-2의 결정)
    - 이유: 기존 서비스는 Hibernate의 `time_zone=Asia/Seoul` 설정으로 DB에 한국 시각을 넣음 (`docs/ai-context/persistence.md` 3절). UTC로 넣으면 같은 DB의 다른 표와 9시간 차이가 남

    | 선택지 | 판단 |
    |---|---|
    | 저장 메서드의 인자로 받음: `save(entity, employeeNumber)` | 처음 구현한 방식. 기존 서비스의 `save(entity)`와 모양이 다르고, 값을 채우는 코드가 `StoreImpl`마다 되풀이됨 |
    | Spring Data의 Auditing 기능: `@CreatedBy` 등과 `ReactiveAuditorAware` (추천, 선택) | 기존 서비스와 같이 `BaseEntity`를 상속하고 `save(entity)`만 부름. `trace_id`도 같은 방식(Reactor Context)으로 넘기고 있음 |
    | 저장 직전 처리를 직접 만듦: `BeforeConvertCallback` | 라이브러리가 이미 하는 일을 다시 만드는 것. Auditing 기능이 안 될 때의 대안으로만 둠 |

    - `ReactiveAuditorAware`가 빈 `Mono`를 돌려주면 오류 없이 그 칸이 빠진 채 저장됨 → 로그인 아이디가 없으면 빈 값이 아니라 오류를 돌려줌 (`AuditConfig`)
    - Auditing은 `save()`로 저장할 때만 동작함. SQL을 직접 쓰면 채워지지 않음
  - 연결 풀 `maxSize`·`maxAcquireTime`, 쿼리 타임아웃을 설정에 명시 (기본값에 기대지 않음) [제안, 값은 미결]
  - 비밀 값: `DB_PASSWORD`는 env·Secret에서만, 접속 URL을 만들 때 비밀번호를 로그에 남기지 않음

### 미결 (이 ADR에서 정하지 않음, 2026-12-14 사용자 결정으로 미결 유지)

| # | 항목 | 정할 시점 |
|---|---|---|

- U3를 별도 ADR로 쓸지는 해당 시점에 정함 (U4는 2026-12-15 결정, 아래 표)
- U4 세부 미결: Q-U4-2 인프라에 기존과 같은 프로브 설정 요청
- U4 세부 중 정한 것 (ADR-039): Q-U4-3 첫 적재는 실패하고 5초 뒤 다시, 횟수 제한 없음 / Q-U4-4 스스로 종료하지 않음

### 미결에서 결정으로 옮긴 항목 (U5 = P1-2 2026-12-14, U8 = P2-1 2026-12-14, U2·U4 = P2-1 2026-12-15, U10 = P4-1 2026-12-24, U7·U9 일부·U11·U2 세부·BlockHound 예외 = P4-1 2026-12-25 사용자 결정)

| # | 항목 | 결정 | 근거 |
|---|---|---|---|
| U5 | 같은 행 동시 수정 규칙 | 마지막 저장 우선. `version` 칼럼·낙관적 잠금 없음 → 충돌 감지 없이 뒤 저장이 앞 저장을 덮어쓸 수 있음 | 팀 DDL 관례에 `version` 칼럼 없음 (PAT-016), `docs/proposals/api_gateway_schema_draft.md` 선택 1B |
| U10 | 스키마 지정 위치, DB 계정과 권한 | SQL과 `@Table`에 `tagw.`을 직접 적음. 계정은 다른 서비스와 같은 `DB_USER`, 권한은 스키마 USAGE와 표 3개의 SELECT, INSERT, UPDATE | 연결 설정(`search_path`)에 기대지 않아 `trg` 표와 섞이지 않음. 취소는 `cancel_yn`이라 DELETE가 필요 없음 |
| U7 | 로컬 테스트 DB | Testcontainers로 개발 DB와 같은 버전의 PostgreSQL을 띄움. Docker가 WSL에만 있어 DB 테스트는 WSL에서 돌리고, Docker가 없는 환경에서는 건너뜀 | WSL에서 PostgreSQL 18.3 기동과 DDL 초안 2회 실행을 확인함 (2026-12-25) |
| U11 | 표 매핑 클래스의 위치 | `domain/model`에 둠 (`domain/model/Api`) | 기존 서비스가 엔티티를 두는 곳과 같음. 어댑터에 행 클래스를 따로 두면 같은 칸의 클래스 2개와 변환 코드가 생김 |
| U2 세부 | `DB_URL`의 파라미터, 인코딩, 로그 | `?` 뒤 파라미터는 모두 거부(허용 목록 없음), `%` 문자도 거부. 드라이버 오류의 호스트와 포트는 서버 로그에만 허용하고 응답에는 넣지 않음. 비밀번호는 어디에도 남기지 않음. `DB_PASSWORD`를 환경 변수 약속(`CLAUDE.md` 4절 11번)에 넣음 | 배포 차트 12개의 값이 모두 `jdbc:postgresql://<호스트>:5432/<DB>` 모양이라 걸리는 값이 없음. 접속 장애 때 어느 서버인지 로그로 알 수 있어야 함 |
| BlockHound 예외 | 리눅스에서 난수를 읽을 때 검출되는 것 | 테스트에서 `sun.security.provider.NativePRNG$RandomIO`의 `readFully` 1개만 검출에서 뺌 (`support/SecureRandomBlockHoundIntegration`). `SecureRandom.nextBytes`나 파일 읽기 전체는 허용하지 않고, 운영 코드와 난수 생성 방식은 바꾸지 않음. 예외가 더 필요하면 먼저 사용자에게 물음 | 난수원 `/dev/urandom`은 기다리지 않고 값을 주는데 파일 읽기라서 검출됨. `trace_id`를 만들 때와 드라이버가 로그인할 때 읽음. 테스트의 난수 방식을 JVM 옵션으로 바꾸는 안은 테스트와 서버의 방식이 달라져 택하지 않음 |
| U9 일부 | 풀 크기와 제한 시간 | 최대 연결 5개, 연결 얻기 3초, 접속 3초, SQL 한 문장 5초. 연결 얻기는 DB가 끊은 연결을 새 연결로 바꾸려고 2번까지 시도하고, 두 번을 합쳐 3초를 넘지 않음 | 개발 DB를 다른 서비스와 함께 써서 연결을 적게 둠. 풀의 기본 동작은 제한 시간을 시도마다 따로 재어 설정의 2배가 걸림 (12/25 WSL 실행: 2초 설정에서 4.0초). 재시도를 끄면 DB가 연결을 끊은 뒤 첫 호출이 실패함 (같은 실행) |
| U3, U9, U12 | 재적재 실패 때 이전 목록, 재적재 주기, 겹침 (2026-12-26 사용자 결정) | 이전 목록을 기한 없이 쓰고 지표로 알림. 주기 30초. 한 번에 하나씩 적재하고 기다리는 적재는 1개로 합침. 개발 서버 복제 수는 1 그대로 | ADR-040 |
| U6 | 원래 문구는 남아 있지 않음 | — | 미결 표에서 처리 기록 없이 빠짐. 원래 내용을 찾지 못해 결정으로 적지 않음 (모름) |
| U2 | `DB_URL`(JDBC 형식) 처리 (2026-12-15 사용자 결정) | ① 엄격 해석. 기존 `DB_URL` 하나를 그대로 받아 `jdbc:postgresql://<호스트>:<포트>/<DB>`에서 호스트·포트·DB 이름만 꺼내 R2DBC 연결 옵션을 직접 만듦 (문자열 치환 아님). 접두어 불일치·호스트·포트·DB 누락·다중 호스트·허용 목록 밖 파라미터·URL 안 사용자 정보·env 누락 → 기동 실패. 비밀번호는 `DB_PASSWORD`, 사용자는 `DB_USER`. URL·호스트·비밀번호를 로그에 남기지 않음 | 같은 원천의 같은 뜻 값을 형식만 바꾸는 것이라 대체값 금지 위반이 아니라고 해석 (빠진 요소를 기본값으로 채우지 않음). 기존 모듈 112곳이 `spring.datasource.url=${DB_URL}` (확인됨(소스)), 기본 프로필 URL은 모두 포트 포함 → 포트 필수 거부와 충돌 없음 (dev·prod 실제 값은 모름). 인프라 요청 없음, 4절 #11 env 약속 유지. 테스트 후보 DBURL-001~012 |
| U4 | 기동 때 DB 불가 (2026-12-15 사용자 결정) | A. 앱은 기동하고 첫 정책 적재 성공 전까지 readiness DOWN. 게이트웨이 경로는 미적재 검사로 503 `1008` 거절 (readiness DOWN만으로는 파드 직접 요청이 막히지 않음). readiness는 첫 적재 성공 뒤 켜진 상태 유지, 이후 DB 장애는 U3. Boot `r2dbc` health는 프로브에 넣지 않음. 설정 오류(U2 거부 조건)는 즉시 기동 실패 | 짧은 DB 중단에 재시작 없이 회복, 장애 중 지표·헬스 조회 가능. 기존 JPA 모듈은 기동 실패 쪽(가정, 미실행) → 기존과 다름을 감수. 배포 템플릿 startupProbe가 readiness 경로를 쓰면 약 120초 뒤 재시작될 수 있음 → 무기한 대기 아님 (확인됨(소스) 템플릿, 게이트웨이 차트는 모름). `1008` = ADR-014. 테스트 후보 DBSTART-001~007 |
| U8 | `--offline` 빌드 첫 의존성 해석 위치 (P2-1, 2026-12-14 사용자 결정) | WSL에서 Maven Central로 첫 1회 온라인 `./gradlew build`, 이후 `--offline`. 사내 저장소·Windows 빌드는 쓰지 않음 | 필요한 jar(webflux·reactor-netty·gateway·archunit·reactor-test)가 로컬 캐시에 없었음 (확인됨(소스) 12/14 캐시 조회). R2DBC 의존을 넣는 작업에서 같은 방식으로 한 번 더 받아야 함. 결과 = ADR2-012 |

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- DB 경로가 논블로킹 → DB 호출마다 격리를 붙일 필요가 없어 격리 누락 실수 여지가 없음 (드라이버의 난수 읽기는 4절 표 "BlockHound 예외")
- 트랜잭션·감사 작성자 전달이 ThreadLocal 없이 한 모델(Reactor)로 통일
- DB 지연·풀 고갈이 스레드를 묶지 않음 → 관리 API 장애가 게이트웨이 경로로 번지지 않음 (게이트웨이 경로는 원래 DB를 쓰지 않음)

### 감수할 것 (Negative)

- 저장소 선례 없음 → 설정·테스트·장애 대응을 처음부터 만듦, 인계자 학습 부담
- `DB_URL` 해석 코드를 직접 만들고 테스트해야 함 (U2 = ①). 허용 파라미터 목록은 dev 실제 값을 확인해야 정할 수 있음
- 기동 시 fail closed(readiness DOWN)를 직접 구현
- 연관 매핑·지연 로딩 없음 → 여러 표를 SQL로 직접 조합
- R2DBC에 Hibernate `time_zone` 같은 설정이 없음 → `timestamp` 칼럼에 넣을 한국 시각을 애플리케이션이 만듦 (`AuditConfig`, P1-2에서는 UTC로 정했으나 2026-12-25에 바꿈)

### 남은 위험 (Risks)

- r2dbc-pool 기본 `maxAcquireTime` = 0(제한 없음, 가정) → 명시하지 않으면 풀이 찼을 때 관리 API·재적재가 매달림
- 취소·타임아웃 때 서버 쿼리가 계속 돌며 연결을 잡고 있을 수 있음 (모름) → `statement_timeout` + ADR2-010
- DB가 다시 시작되면 끊긴 연결이 풀에 남아, 2~3개면 첫 호출이, 5개면 처음 두 번이 실패한 뒤 복구됨 (12/25 WSL에서 잼). 시도 횟수를 늘리면 한 번에 기다리는 시간이 짧아져 늘리지 않음 → 관리 API는 `9999`로 답하고, 부르는 쪽이 저장됐는지 확인한 뒤 다시 보냄. 첫 라우트 적재는 5초마다 다시 하므로 견딤 (ADR-039)
- SQL을 보낸 뒤 DB나 네트워크가 응답 없이 멎으면 `statement_timeout`(DB가 중단하는 방식)으로는 끊지 못함 → 저장소를 부르는 쪽에서 전체 제한 시간을 걸고, 그 뒤 풀의 자리가 돌아오는지 확인함. 관리 API는 트랜잭션 바깥인 컨트롤러에서 20초로 제한하고 자리가 돌아오는 것을 확인함 (`ApiControllerTimeoutTest`). 라우트 적재는 10초로 제한하고 자리가 돌아오는 것을 확인함 (ADR-039)
- 저장 도중 네트워크가 끊겨 DB가 끝까지 돌아오지 않으면 되돌리기의 답도 오지 않아, 소켓이 끊길 때까지 풀의 자리가 남을 수 있음 (미확인. 테스트는 DB가 돌아오는 경우만 봄)
- 접속은 받고 응답하지 않는 DB: 연결은 최대 5개를 넘지 않지만, 답 없는 접속이 5자리를 모두 차지하면 재적재와 관리 API가 실패함 → ADR-040 4-4절
- 커밋 뒤·발행 전 프로세스 종료 또는 신호 유실 → 다음 주기까지 인스턴스별 목록이 다를 수 있음 (취소한 라우트가 그동안 열려 있을 수 있음). 상한은 ADR-040 4-2절
- 테스트가 지나지 않은 드라이버·풀 경로에 BlockHound가 잡는 블로킹이 더 있을 수 있음 (모름) → ADR2-001에서 확인
- WebFlux + Thymeleaf + R2DBC 조합 문제 (ADR-001 7절 "다시 검토할 조건")
- 테스트 환경: DB 테스트는 Docker가 있는 WSL에서만 돎 (U7). 다른 곳에서 돌리면 건너뛰므로 통과로 세지 않음
- 공용 dev DB 연결 수 = 복제 수 × 풀 크기 → 작게 잡아야 함 (U9)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR2-001 | BlockHound 설치 상태에서 관리 API register·modify·cancel·scroll, 기동 적재, 신호 재적재 실행 | 검출 0건 | 저장소 부분만 확인 (12/25 WSL, `ApiStoreTest` 22건): 저장, 조회, 연결 맺기에서 난수 읽기(4절 표 "BlockHound 예외") 말고는 검출 0건. 관리 API의 register, modify, cancel도 검출 0건 (12/27 WSL, `ApiControllerTest`, `ApiManagementTest`). scroll도 검출 0건 (12/28 WSL, `ApiScrollTest`). `R2dbcEntityTemplate`의 `.as(DTO)`는 첫 조회 때 클래스 파일을 읽어 검출됨 → 쓰지 않고 엔티티로 읽어 옮김. 신호 재적재도 검출 0건 (12/28 WSL, `RouteSyncTest`) |
| ADR2-002 | DB 없이 기동 | U4 = A: 기동됨, readiness DOWN, 게이트웨이 경로 503 `1008`, DB 복구 뒤 첫 적재 성공 → readiness UP | 확인됨(실행) (2026-12-25 WSL, `RouteFirstLoadTest`). 라우트를 설정 파일에서 가져오면 DB 없이도 readiness UP이고 로그인과 전달이 됨 (`DatabaseUnavailableTest`) |
| ADR2-003 | 적재 뒤 DB 중단 → 재적재 주기 경과 | 이전 목록 유지 + 실패 지표 증가 (ADR-040) | 확인됨(실행) (2026-12-28 WSL, `RouteSyncTest`, `RouteServiceTest`) |
| ADR2-004 | 풀 `maxSize`보다 많은 관리 요청 동시 실행 | `maxAcquireTime` 뒤 오류 응답, 같은 시간 게이트웨이 경로 지연 기준 이내 | 저장소 부분만 확인 (12/25 WSL, `ApiStoreTest`): 풀이 차면 제한 시간 뒤 오류, 연결을 돌려주면 다시 됨. 게이트웨이 경로 지연은 미확인 |
| ADR2-005 | 트랜잭션 중 제약 위반 | 부분 기록 없음, Redis 신호 미발행 | 부분 기록 없음은 확인됨(실행) (2026-12-27 WSL, `ApiTransactionTest`). 저장이 거절(400)되면 신호를 보내지 않는 것은 확인됨(실행) (12/28 WSL, `RouteSignalTest`). DB 제약 위반 때의 신호는 미확인 |
| ADR2-006 | 커밋 뒤 Redis 발행 실패 | DB 반영 유지, 다른 인스턴스가 재적재 주기 안에 반영 | 확인됨(실행) (2026-12-28 WSL, `RouteSyncTest`의 SYNC-003. 주기 메서드를 직접 불러 봄) |
| ADR2-007 | 같은 행 동시 modify | 두 요청 모두 성공, 뒤에 커밋한 값이 남음 (U5 = 마지막 저장 우선) | 미확인 |
| ADR2-008 | 검증된 로그인 아이디 있음 / 없음 | 등록/수정 기록 칸 = 그 로그인 아이디 / 거절 | 저장소 부분은 확인됨(실행) (2026-12-25 WSL, `ApiStoreTest`, `ApiStoreConcurrencyTest`: 동시에 저장하는 4건이 섞이지 않음, 첫 저장 포함 블로킹 검출 0건). 관리 API가 토큰의 로그인 아이디로 저장하는 것도 확인됨(실행) (2026-12-27 WSL, `ApiControllerTest`) |
| ADR2-009 | `scroll` `page_size + 1` 경계 | `has_next` 정확 | 확인됨(실행) (2026-12-28 WSL, `ApiScrollTest`): 행 수가 `page_size`와 같음, 1건 많음, 1건 적음, 이어 읽기 |
| ADR2-010 | DB 응답 지연 주입 (긴 쿼리) | 관리 API 타임아웃 응답, 게이트웨이 경로 영향 없음, 서버 쪽 쿼리 종료(`pg_stat_activity`) 확인, 연결이 풀로 돌아옴 | 저장소 부분만 확인 (12/25 WSL, `ApiStoreTest`): SQL 제한 시간 뒤 DB가 중단하고 연결을 다시 쓸 수 있음. 관리 API는 제한 시간 뒤 `9999`이고 연결이 풀로 돌아옴 (저장 12/27, 목록 조회 12/28 WSL, `ApiControllerTimeoutTest`). 그동안 게이트웨이 경로가 받는 영향은 미확인 |
| ADR2-011 | 재적재 트랜잭션 도중 다른 표 변경 커밋 | `REPEATABLE READ`로 스냅샷이 한 시점 기준으로 일관됨 | 미확인 |
| ADR2-012 | `./gradlew --offline build` | 성공 (U8 해결 뒤) | 확인됨(실행) 12/14 첫 온라인 빌드 뒤 `--offline clean build` 성공, 12/15 재실행 성공 (P2-1 골격, R2DBC 의존 없는 상태). R2DBC 의존을 더한 뒤 12/25 WSL `--offline build` 성공 (707건 중 실패 0, 건너뜀 1) |
| ADR2-013 | 잘못되거나 일부만 유효한 정책 데이터 적재 (예: 없는 API를 가리키는 권한) | 스냅샷 교체 안 함, 기존 스냅샷 유지 + ERROR 로그·지표 | 라우트 부분만 확인 (12/25 WSL, `DatabaseRouteTest`): 이전 목록 유지와 ERROR 로그. 권한, 정책 표와 지표는 미확인 |
| ADR2-014 | 재적재 두 건을 겹쳐 실행, 먼저 시작한 쪽이 늦게 끝나게 함 | 오래된 적재가 새 스냅샷을 덮지 않음 (U12 방식대로) | 라우트 부분만 확인 (12/25 WSL, `DatabaseRouteTest`): 겹친 적재를 차례로 실행해 나중에 저장한 값이 남음. Redis 신호와 주기의 겹침도 확인함 (12/28 WSL, `RouteSyncTest`). 권한, 정책 표는 미확인 |
| ADR2-015 | 관리 API 커밋 뒤 Redis 발행 전 프로세스 종료 (발행 생략으로 흉내) | 다른 인스턴스가 재적재 주기 안에 반영 | 미확인 |
| ADR2-016 | 앱 종료 | 풀이 닫히고 연결이 반환됨 | 통과 (12/25 WSL, `ApiStoreTest`): 컨텍스트가 끝나면 풀이 닫히고 DB 쪽 연결도 없어짐 |

- 이 표 밖에서 다루는 것 (Codex 검토 지적 중 DB 접근 방식과 독립된 것)
  - 관리 API 인가 (허가되지 않은 호출자의 register·modify·cancel 거절) → 완료 조건 REG-008, open-questions Q24 (P1-4)
  - Pub/Sub 중복·역순 신호, 인스턴스 사이 정책 반영 → 완료 조건 SYNC-001~004 (P4-6)

## 7. 다시 검토할 조건

- U2에서 `DB_URL` 변환·새 env 모두 불가할 때 → B 재검토
- ADR2-001에서 난수 읽기 말고 r2dbc 드라이버·풀의 다른 블로킹 검출 또는 안정성 문제가 확인될 때
- 일정상 학습 비용을 감당하지 못할 때 (P4-1 지연)
- 게이트웨이 요청 경로가 DB를 직접 읽어야 하는 요구가 생길 때 (메모리 스냅샷 구조가 바뀔 때)
- 저장소가 Java 21 이상으로 올라가 가상 스레드로 JDBC 대기 비용을 줄일 수 있을 때

## 8. 참고 (References)

- 모듈 `CLAUDE.md` 1·2·5·7절, ADR-001 (WebFlux), ADR-004 (starter 미사용)
- ai-context `persistence.md`, `patterns.md` (PAT-011·014·015·016·025·027), `open-questions.md` (Q8·Q9·Q20·Q21·Q24)
- 참고 모듈 (확인됨(소스), 2026-12-14 Grep·Glob): `bond_market_making_order`·`risk_management` `build.gradle`·`application-*.properties`·저장소 클래스, `algorithm_matching_engine`·`exture` `build.gradle`
- 노션 작업 일지 "P1-1 ADR-002 DB 접근 방식 결정 (#2)"
- 외부 교차 검증: `docs/reviews/ADR-002-review-codex-20261214.md` (로컬 Codex, 종합 판정 "보완 후 채택", 지적 9건 → 수용 6·일부 수용 2·범위 밖 1, 이 ADR에 반영)
- 완료 조건 REG-008·SYNC-001~004 (노션 작업 일지 2.2 → GitHub 이슈)
- Spring Data R2DBC·Spring Framework 트랜잭션(reactive)·r2dbc-pool·HikariCP 공식 문서 (이 환경에서 확인 안 함 → 표의 "가정" 항목)
