# API Gateway 데이터 모델·DDL

- 상태: P1-2 데이터 모델 결정(2026-12-14)과 P4-1 확정(2026-12-24, ADR-036)을 반영함. 2026-12-24 사용자가 개발 DB에 실행함.
- DDL: `api_gateway_schema_draft.sql` (파일 이름만 초안이고 내용은 확정본). 앱 계정은 `<APP_ROLE>`로 적음.
  - 등록/수정 기록 칼럼의 설명 12개는 개발 DB에 실행한 뒤인 2026-12-25에 고침 (한국 시각, 로그인 아이디). 개발 DB에는 `api_gateway_column_comment_draft.sql`로 따로 반영함 (미실행)
- 근거: 팀 SQL 관례와 `0.etc/database/0.1/3.create-table-index.sql`을 대조함. 팀 관례를 우선해 컬럼 `NULL`·`NOT NULL`·`CHECK`와 FK를 두지 않음.

## 1. 팀 SQL에서 확인한 형식

읽기 전용으로 `C:\project_if\tradegene_woori\0.etc` SQL을 조사하고 신규 표·칸 변경·인덱스·DML 사례를 비교함.

| 관찰한 팀 형식 | 확인 근거 | 적용 |
|---|---|---|
| `CREATE TABLE IF NOT EXISTS <schema>.<table>`, identity PK | `0.etc/database/0.1/3.create-table-index.sql` 및 신청 DDL | 동일 형식 적용 |
| 감사 칸 `created_by varchar(20)`, `created_at timestamp`, `last_modified_by varchar(20)`, `last_modified_at timestamp`, `cancel_yn varchar(1)` | `3.create-table-index.sql`의 `trg.menus`, `trg.menu_authorities` | 세 표에 적용 |
| 컬럼 `NULL`·`NOT NULL`·`CHECK`를 쓰지 않고 FK도 두지 않음 | `3.create-table-index.sql` 및 사용자가 정한 팀 관례 | 그대로 적용. 필수값과 활성 `cancel_yn='N'` 보장은 앱 책임 |
| 인덱스 이름 `<table>_ix01`, `<table>_ux01`; 메뉴 식별자 길이 10, 이름 길이 200, 경로 길이 255 | `3.create-table-index.sql`의 `menus` | API 식별자·이름·경로 길이에 적용 |
| `trg` 스키마가 기존 DDL에서 반복됨 | 0.etc 조사 | 독립 모듈은 새 스키마를 쓴다는 대표이사 지시에 따라 `tagw` 결정. `t+모듈 머리글자` 작명 관례는 `trg`, `tmim`에서 추정한 것임 |

## 2. 결정된 표 구성

| 표 | 쉬운 설명 | 칸·키·인덱스 |
|---|---|---|
| `tagw.apis` | 어떤 메서드·경로를 어느 서비스로 전달할지 기록. 한 행 = 라우트 1개 (서비스 단위 또는 API 단위, ADR-036) | 감사 칸·`cancel_yn`; `api_identification varchar(10)`, `api_name varchar(200)`, `http_method varchar(10)`, `request_path varchar(255)`, `service_name varchar(100)`; `apis_ix01(api_identification)`, 활성 메서드+경로 UNIQUE `apis_ux01` |
| `tagw.api_authorities` | 어떤 역할이 API를 사용할 수 있는지 기록 | 감사 칸·`cancel_yn`, `api_id bigint`, `role_id bigint`; `api_authorities_ix01(role_id)`, 활성 API+역할 UNIQUE `api_authorities_ux01` |
| `tagw.api_policies` | API별 사용량 제한·타임아웃·서킷 브레이커 정책 기록 | 감사 칸·`cancel_yn`, `api_id bigint`, 기존 정책 칸 유지. `version`, `rate_limit_scope`, FK 제거; 활성 API당 정책 UNIQUE `api_policies_ux01` |

역할 권한만 사용하고 사용자 직접 허용 표는 만들지 않는다. `role_id`에는 `trg.roles.id` 값을 저장한다. 관리 API 등록 시 common-query로 역할 존재를 조회하는 방식은 제안이다. `access_pattern_type_code` 제외 근거·조사 사실은 [`auth.md` §1.6](../ai-context/auth.md#16-역할메뉴-권한-표와-access_pattern_type_code)에 기록되어 있으므로 여기서 반복하지 않는다.

등록·수정·취소·목록 조회는 기존 관리 API 계약(`register`·`modify`·`cancel`·`scroll`, `cancel_yn`, `page_size + 1` keyset 조회)을 따른다. 활성 행에만 유일성을 적용해 취소 이력은 보존한다.

## 3. 결정 기록

| 항목 | 추천 | 결정 | 영향·근거 |
|---|---|---|---|
| 1. 동시 수정 | B. 마지막 저장 우선 | **B 결정됨** | 팀 관례에 없는 `version` 칼럼을 제거. 충돌 감지 없이 뒤 저장이 앞 저장을 덮어쓸 수 있음 |
| 2. 시각 | A. `timestamp` + 앱 UTC 저장 | **A 결정됨** → 2026-12-25에 한국 시각으로 바꿈 (ADR-002) | 팀 등록/수정 기록 칸 형식 사용. 기존 서비스의 표와 시각을 맞춤 |
| 3. 스키마 | 독립 모듈용 새 스키마 | **`tagw` 결정됨** | 대표이사 지시. `trg`, `tmim`에서 `t+모듈 머리글자` 규칙을 추정 |
| 4. 권한 연결 | 역할↔API N:N만 사용 | **결정됨** | `trg.menus`·`menu_authorities` 구조를 따름. 직접 사용자 허용 표 및 `access_pattern_type_code` 없음 |
| 5. 사용량 한도 | A. API별 전체 한도 | **A 결정됨** | `rate_limit_scope` 제거 |
| 필수 입력·활성 행 | DB 제약으로 보장 | **앱에서 보장 결정됨** | 팀 관례에 따라 컬럼 제약·FK는 없음. P4 시험 항목으로 관리 |
| 등록 단위 | 서비스 단위로 시작, 필요한 서비스만 API 단위 | **결정됨** (12/24) | ADR-036. 한 서비스에는 한 방식만 둠 |
| `target_path` | 뺌 | **뺌** (12/24) | 하위 경로는 `request_path`에서 앞의 두 칸을 뗀 값임 (ADR-036) |
| 스키마 지정 위치 | SQL과 `@Table`에 `tagw.`을 직접 적음 | **결정됨** (12/24) | 연결 설정(`search_path`)에 기대지 않아 `trg` 표와 섞이지 않음 (ADR-002 U10) |
| DB 계정과 권한 | 다른 서비스와 같은 계정. 스키마 USAGE, 표 3개의 SELECT, INSERT, UPDATE | **결정됨** (12/24) | 행을 지우지 않으므로 DELETE 없음. identity 칸은 시퀀스 권한 없이 INSERT 됨 (확인됨(실행), PostgreSQL 16.11) |
| `api_identification` | `API` + 숫자 7자리, 등록할 때 입력 | **결정됨** (12/24) | 역할 식별자(`ROLE000001`)처럼 입력값을 그대로 저장 |
| `service_name` 길이 | `varchar(100)` | **결정됨** (12/24) | 지금 가장 긴 이름 33자 |
| `timeout_ms` | 비어 있으면 공통값 130초 | **결정됨** (12/24) | 0과 음수는 앱에서 거절. API별 값은 P4-8 |
| U11 행 매핑 방식 | P4-1에서 결정 | **P4-1로 연기됨** | 구현 시 업무 모델과 DB 행 객체 구성 결정 |

선택지 기록 (추천 → 결정): **1B** 마지막 저장 우선, **2A** `timestamp`+앱 UTC (2026-12-25에 한국 시각으로 바꿈, ADR-002), **3B** 독립 스키마 `tagw`, **4C** 역할만 사용하여 API와 N:N 연결, **5A** API별 전체 한도. 다섯 항목 모두 추천과 사용자 결정이 일치한다.

### 남은 미결

- `role_id` 등록 시 common-query 존재 확인은 제안이며 구현 시 확인 필요.

## 4. DDL 작성 기준과 위험

- 팀 관례대로 컬럼 `NULL`·`NOT NULL`·`CHECK`, FK를 넣지 않는다. PK와 활성 행 partial UNIQUE 인덱스는 유지한다.
- 필수값과 `cancel_yn='N'` 입력은 애플리케이션이 보장해야 한다. P4 시험에서 필수 입력 누락 거절 및 새 활성 행의 `cancel_yn='N'` 저장을 확인한다.
- 스키마 생성, 표, 칸 설명, 권한을 한 트랜잭션으로 실행한다. 실행은 사용자가 한다.
- 초기 정책 데이터가 미정이므로 DML 없음. DROP·기존 데이터 UPDATE 없음.
- 확인: 임시 PostgreSQL 16.11에서 두 번 실행해 오류 없음, 활성 행의 중복 거절, 앱 계정의 DELETE 거절 (확인됨(실행)). 개발 DB에 만든 표 3개와 앱 계정 권한 (보고됨(12/24 사용자 조회 결과)). R2DBC로 읽고 쓰는 것은 미확인.

## 5. PAT 및 근거 문서

- `docs/ai-context/patterns.md` PAT-016에 팀의 DDL 칼럼·인덱스 관례와 앱 보장 위험을 반영한다.
- `access_pattern_type_code`의 검증된 근거·사실은 [`docs/ai-context/auth.md` §1.6](../ai-context/auth.md#16-역할메뉴-권한-표와-access_pattern_type_code)을 참조한다.
- 등록 단위는 ADR-036, 스키마 지정 위치와 DB 계정은 ADR-002 U10을 참조한다.
