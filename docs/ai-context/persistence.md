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

## 3. 감사 칸 (VERIFIED-SRC)

- `tradegene-starter/src/main/java/com/tradegene/base/BaseEntity.java`
  - `@MappedSuperclass`, 칸 `createdBy`·`createdAt`·`lastModifiedBy`·`lastModifiedAt` (24~27행)
  - `prePersist`(29~44) / `preUpdate`(47~59): `createdBy`·`lastModifiedBy` = `WorkContextHolder.getContext().getEmployeeNumber()`, 문맥이 없으면 `"unknown"`, 시각 = `LocalDateTime.now()`
- 의미: 업무 데이터의 작성자 기록이 요청 헤더 `employee_number`에서 옴 → 게이트웨이의 신원 헤더 교체가 감사 기록 정확성에 직접 영향 (INFERRED)

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| 표 이름 snake_case 복수형(예외 있음), 감사 칸 4개, `cancel_yn` | REUSE | 기존 표와 같은 모양 |
| JPA `BaseEntity` 상속 | ADAPT | WebFlux에서는 ThreadLocal이 없음 → 저장할 때 사번을 인자로 받아 `ApiStoreImpl`이 감사 칸을 채움. 사번이 없으면 거절 |
| JPA 자체 | AVOID | 요청 경로 블로킹 금지 → R2DBC (ADR-002 채택 2026-12-14) |
| 트랜잭션 안에서 외부 호출·메시지 발행 | AVOID [제안] | 게이트웨이는 커밋 뒤 Redis 신호 발행 (ADR-002) |
| 동시 수정 보호 없음 | ADAPT | P1-2에서 마지막 저장 우선 결정, `version` 칼럼 없음 (2026-12-14); 뒤 저장이 앞 저장을 덮어쓸 수 있음 |
| DDL 초안 위치·실행 주체 | REUSE | 사용자가 만들고 실행 |
| 스키마 이름 | DECIDED | 독립 모듈용 스키마명 `tagw` 결정 (2026-12-14 사용자 결정; `trg`·`tmim`에서 `t+모듈 머리글자` 규칙은 추정). `tagw`는 DB `search_path`에 없음. SQL과 `@Table`에 `tagw.`을 직접 적음 (2026-12-24 사용자 결정, ADR-002 U10). 기존 엔티티는 `@Table`에 스키마를 적지 않음 (PAT-016) |
