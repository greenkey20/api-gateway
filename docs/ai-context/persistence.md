# PostgreSQL·영속성

## 1. 기술 (VERIFIED-SRC)

- JPA (Hibernate) + Spring Data JPA가 기본
  - `JdbcTemplate` 사용 0 (`bond_algorithm` `NativeSql.java` 주석에만 "종전 JdbcTemplate"으로 나옴 — JPA 전환 완료)
  - MyBatis·Flyway·Liquibase 의존 없음 (모든 `build.gradle`)
- 스키마 변경 = `_algo_ddl` 참고 초안 + 사용자 실행 (루트 `CLAUDE.md` 1·3절). 숫자 = `numeric(30,10)`
- 접속 = 환경 변수 `DB_URL`·`DB_USER`·`DB_PASSWORD`
- 시간대: `spring.jpa.properties.hibernate.jdbc.time_zone` 설정 키 존재 (`common` dev). 규약은 루트 `CLAUDE.md` 6절
- Querydsl `JPAQueryFactory`: 18개 모듈 (파일 수 예: data_management_query 19 · common_query 11 · krx_bond_interface_query 7 · rule_query 5 · risk_management 1, starter 1) → 조회 모듈 위주
- 참고 모듈 2개 상세 (VERIFIED-SRC, 2026-12-14 Grep·Glob, ADR-002 조사)
  - `bond_market_making_order`(폴더 이름 단수)·`risk_management` = MVC + starter + JPA + PostgreSQL JDBC 드라이버 `runtimeOnly` (bond `build.gradle:50`, risk `build.gradle:52`). risk는 Querydsl JPA 5.6.1 OpenFeign 포크 (`build.gradle:68~70`)
  - 접속 `spring.datasource.url/username/password` = `${DB_URL}`·`${DB_USER}`·`${DB_PASSWORD}` + `org.postgresql.Driver` → `DB_URL`은 JDBC URL 형식 (bond `application-dev.properties:4~7`, risk `:3~6`)
  - Hikari 설정 키 없음 → 기본값 사용 (기본값 자체 = UNCONFIRMED)
  - `hibernate.jdbc.time_zone=Asia/Seoul`·`open-in-view=false` (bond `:10·11`, risk `:8·9`)
  - 트랜잭션 메서드 안에서 Feign 조회·Kafka 발행 (bond `BondMarketMakingOrderService.java:61·94·100`)
  - `@Version`·`@Lock`·`isolation=`·`propagation=` 0건 → 동시 수정 보호 없음
  - 실제 DB를 쓰는 테스트 없음 (bond `src/test` 없음, risk `src/test`에 `@SpringBootTest`·`@DataJpaTest`·Testcontainers·H2 0건)
  - 기본 프로필 `application.properties` 4~6행에 DB 접속 값이 들어 있음 (값은 옮기지 않음) → 게이트웨이는 따르지 않음
- WebFlux 모듈 `algorithm_matching_engine`·`exture`는 DB 미사용 (VERIFIED-SRC: `build.gradle`에 JPA·JDBC·R2DBC·드라이버 없음, 소스·설정에 `datasource`·`Repository`·`DatabaseClient` 0건) → 저장소에 WebFlux + DB 선례 없음

## 2. 저장 계층 (VERIFIED-SRC, common Menu 기준)

- 포트: `application/ports/out/MenuReader.java`·`MenuStore.java`
- 구현: `infrastructure/adapter/database/MenuReaderImpl.java`·`MenuStoreImpl.java`·`MenuRepository.java`
- 엔티티: `Menu.java` 9행 `@Table(name = "menus")` 형식의 복수형 snake_case 표 이름 (common 예외 `business_open_close`), `@Table`에 스키마 없음, `@GeneratedValue(strategy = GenerationType.IDENTITY)` (`Menu.java`)
- UNCONFIRMED 스키마 지정 위치 (`DB_URL` 안인지 등)

## 3. 등록/수정 기록 칸 (VERIFIED-SRC)

- `tradegene-starter/src/main/java/com/tradegene/base/BaseEntity.java`
  - `@MappedSuperclass`, 칸 `createdBy`·`createdAt`·`lastModifiedBy`·`lastModifiedAt` (24~27행)
  - `prePersist`(29~44) / `preUpdate`(47~59): `createdBy`·`lastModifiedBy` = `WorkContextHolder.getContext().getEmployeeNumber()`, 문맥이 없으면 `"unknown"`, 시각 = `LocalDateTime.now()`
- `employeeNumber`에 들어가는 값: 로그인 아이디 = `users.user_defined_field` (`varchar(20)`). `users.id`(사용자 ID, 숫자)가 아님
  - 화면이 로그인할 때 `user_defined_field`를 세션의 `username`에 넣고, 요청마다 헤더 `employee_number`로 보냄 (`tradegene-web`의 `use-api-headers.ts`)
  - 서비스의 starter가 그 헤더를 `WorkContext.employeeNumber`에 넣고, `BaseEntity`가 꺼내 씀
- 의미: 업무 데이터의 작성자 기록이 요청 헤더 `employee_number`에서 옴 → 게이트웨이의 신원 헤더 교체가 등록자와 수정자 기록의 정확성에 직접 영향 (INFERRED)
- DB에 들어가는 시각은 한국 시각임 (VERIFIED-SRC, 설정과 `0.etc`의 SQL)
  - 컨테이너의 JVM 시간대는 UTC이고, 확인한 8개 서비스에 모두 `spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Seoul`이 있음
  - 같은 버전의 Hibernate(6.6.53)와 이 설정으로 임시 PostgreSQL에 저장해 봄: `now()`가 10:07이면 DB에는 19:07로 들어감 (VERIFIED-RUN, 2026-12-25. 기존 서비스를 띄운 것은 아님)
  - `0.etc`의 `DML_20261113_30`에도 "정상 저장값 = 한국 시각"이라고 적혀 있고, UTC로 들어간 행을 한국 시각으로 고침
- 게이트웨이의 `base/BaseEntity`가 starter와 다른 점

  | starter | 게이트웨이 | 이유 |
  |---|---|---|
  | JPA의 `@PrePersist`, `@PreUpdate`에서 채움 | 칸에 `@CreatedBy` 등을 붙이고 Spring Data가 저장 직전에 채움 (`AuditConfig`) | JPA 애너테이션은 R2DBC에서 동작하지 않음 |
  | 로그인 아이디를 스레드에 묶인 `WorkContext`에서 꺼냄. `WorkContext`가 없으면 `"unknown"`, 있는데 값이 null이거나 비었으면 그대로 저장 | Reactor Context에서 꺼냄 (`RequestAttributes.EMPLOYEE_NUMBER`). 없거나 비었거나 공백이면 `0001`로 거절 | WebFlux는 처리 도중 스레드가 바뀜. 대체값 금지 |
  | `LocalDateTime.now()`를 칸마다 부름. Hibernate가 DB에 한국 시각으로 바꿔 넣음 | 한국 시각을 만들어 넣음, 마이크로초까지. 등록할 때 두 시각이 같음 | R2DBC에는 시간대를 바꿔 주는 설정이 없음. DB 칸이 마이크로초까지임 |
  | 값이 바뀌지 않으면 UPDATE를 보내지 않음 | 늘 UPDATE하고 수정자와 수정 시각이 바뀜 | R2DBC에는 바뀐 칸을 찾는 기능이 없음 |
  | 수정할 때 기록 칸은 flush 때, 돌려받은 객체에 채워짐 | 저장 직전에 넘긴 객체에 채워짐 | Spring Data R2DBC의 동작 |
  | getter가 없음 | `@Getter`만 있음 | 관리 API 응답과 테스트에서 읽어야 함. setter는 없어 코드가 직접 쓰지 못함 |
  | `@SuperBuilder`, `@AllArgsConstructor` | 없음 | 두면 코드가 기록 칸 값을 직접 넣을 수 있음 |
  | `created_by`, `created_at`에 표시 없음 | `@InsertOnlyProperty` | R2DBC는 수정할 때 모든 칸을 UPDATE에 넣음. 빼지 않으면 등록자가 덮어써짐 |

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| 표 이름 snake_case 복수형(예외 있음), 등록/수정 기록 칸 4개, `cancel_yn` | REUSE | 기존 표와 같은 모양 |
| JPA `BaseEntity` 상속 | ADAPT | 게이트웨이용 `BaseEntity`를 상속함. 다른 점은 3절 표 |
| 없는 번호로 `save` | ADAPT | JPA는 예외를 내고 저장하지 않지만(Hibernate 6.6.53, `OptimisticLockException`, VERIFIED-RUN 2026-12-25) R2DBC는 오류 없이 아무 행도 바꾸지 않음 → 도메인 서비스가 먼저 조회해 확인함 |
| JPA 자체 | AVOID | 요청 경로 블로킹 금지 → R2DBC (ADR-002 채택 2026-12-14) |
| 트랜잭션 안에서 외부 호출·메시지 발행 | AVOID [제안] | 게이트웨이는 커밋 뒤 Redis 신호 발행 (ADR-002) |
| 동시 수정 보호 없음 | ADAPT | P1-2에서 마지막 저장 우선 결정, `version` 칼럼 없음 (2026-12-14); 뒤 저장이 앞 저장을 덮어쓸 수 있음 |
| DDL 초안 위치·실행 주체 | REUSE | 사용자가 만들고 실행 |
| 스키마 이름 | DECIDED | 독립 모듈용 스키마명 `tagw` 결정 (2026-12-14 사용자 결정; `trg`·`tmim`에서 `t+모듈 머리글자` 규칙은 추정). `tagw`는 DB `search_path`에 없음. SQL과 `@Table`에 `tagw.`을 직접 적음 (2026-12-24 사용자 결정, ADR-002 U10). 기존 엔티티는 `@Table`에 스키마를 적지 않음 (PAT-016) |
