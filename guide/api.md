# API 규격

## SDK 로그인

`POST /api/user/login`은 로그인 아이디와 비밀번호로 게이트웨이 토큰을 발행합니다. 토큰 없이 부를 수 있는 업무 API는 이것 하나입니다. 설정 `gateway.login.enabled`가 `true`인 환경에서만 열리고, 꺼져 있으면 404 `1003`입니다. 토큰의 내용과 검증은 [authentication.md](authentication.md)에 있습니다 (ADR-033).

요청

```json
{"user_defined_field": "로그인 아이디", "password": "비밀번호"}
```

응답 (200, `Cache-Control: no-store`)

```json
{"status":"success","content":{"access_token":"...","token_type":"Bearer","expires_in":36000,"user_id":101}}
```

| 칸 | 뜻 |
|---|---|
| `access_token` | 게이트웨이 토큰. 이후 요청에 `Authorization: Bearer <access_token>`으로 보냄 |
| `token_type` | 항상 `Bearer` |
| `expires_in` | 유효 시간(초). 36000 = 10시간 |
| `user_id` | 사용자 번호 (숫자) |

| 상황 | 응답 |
|---|---|
| 로그인 아이디 또는 비밀번호 누락 | 400 `0001` |
| 요청 본문이 JSON이 아님 | 400 `1009` |
| 없는 로그인 아이디, 비밀번호 오류, 5회 초과, 사용 정지 | 401 `1001` (사유는 구분하지 않음) |
| common에 연결할 수 없음, common 오류, common 토큰이 없거나 잘못됨 | 503 `1005` |
| 5초 안에 common의 응답이 끝나지 않음 | 504 `1006` |

common은 비밀번호가 5회 틀리면 계정을 잠급니다. 게이트웨이는 로그인 호출을 자동으로 다시 하지 않으며, SDK도 자동으로 다시 하지 않아야 합니다.

부르는 프로그램(Python SDK, Excel Add-in)이 지킬 규칙 (ADR-037)

- 비밀번호는 실행할 때 입력받고 저장하지 않습니다.
- 토큰은 메모리에만 두고 파일과 로그에 남기지 않습니다.
- 401을 받으면 자동으로 다시 로그인하지 않고 사용자에게 로그인을 요청합니다.
- 오래 도는 프로그램은 로그인한 시각과 `expires_in`으로 만료 시각을 계산하고, 그 전에 작업이 끝나는지 시작할 때 확인합니다.

## 하위 서비스 호출

`/app/<서비스>/<경로>`로 부르면 앞의 두 칸을 떼고 `http://<서비스>:8000/<경로>`로 전달합니다. 예: `/app/bond-order/api/...` → `bond-order`의 `/api/...` (ADR-032). 연결된 서비스 목록은 [configuration.md](configuration.md) 5절에 있습니다.

응답을 받지 못했을 때 할 일

| 응답 | 뜻 | 부르는 쪽이 할 일 |
|---|---|---|
| 401 `1001` | 전달하기 전에 거절함 | 사용자에게 로그인을 요청 (위 "SDK 로그인" 절의 규칙) |
| 503, 504, 500 | 처리 여부를 확실히 알 수 없음 | 주문을 다시 보내지 않고 주문 상태를 조회 |
| 응답이 중간에 끊김 | 처리 여부를 확실히 알 수 없음 | 같음 |

- 게이트웨이는 전체 130초까지 기다립니다 → 부르는 쪽의 시간 제한은 130초보다 길게 둡니다 (ADR-034).
- 게이트웨이는 요청을 스스로 다시 보내지 않습니다. 부르는 쪽이 주문을 다시 보내면 새 주문으로 전달됩니다.

## 게이트웨이 오류 응답

게이트웨이가 직접 생성하는 오류 응답은 아래 공통 형식을 사용합니다. 오류 본문 칸 이름은 camelCase입니다.

```json
{
  "status": "error",
  "content": {
    "errorCode": "1001",
    "errorMessage": "인증에 실패했습니다.",
    "extraMessage": "인증에 실패했습니다."
  }
}
```

`errorCode`는 4자리 숫자 문자열입니다. 어느 서비스에서나 같은 뜻인 범용 오류(필수 입력 누락, 업무 규칙 위반, 입력값 오류, 시스템 오류)는 기존 MSA의 공통 코드(`0001`·`0002`·`0003`·`9999`)와 같은 값과 같은 뜻으로 씁니다. 게이트웨이에만 있는 상황은 `1xxx` 코드를 씁니다. 게이트웨이는 공통 라이브러리(starter) `ErrorInfo`를 고치지 않고 같은 값을 직접 정의합니다.

`extraMessage`는 기존 MSA와 같게 오류 문구를 담고, 추가 정보가 있으면 `오류 문구 - 추가 정보` 꼴입니다 (예: `필수 입력 파라미터가 누락되었습니다. - api_name`). 게이트웨이가 처리하지 못한 예외(`9999`)는 기존 MSA와 같게 예외 원문입니다.

| 코드 | HTTP | 의미 | 반환 조건 |
|---|---:|---|---|
| `0001` | 400 | 필수 입력 누락 | 관리 API나 로그인 요청에 필수 칸이 없음. `extraMessage` = `문구 - 칸 이름` |
| `0002` | 400 | 업무 규칙 위반 | 관리 API 등록·수정 결과가 이미 있는 활성 행과 겹침 (예: 같은 `http_method`·`request_path`). `extraMessage` = `문구 - 무엇이 잘못됐는지` |
| `0003` | 400 | 입력값 오류 | 관리 API 요청 칸의 형식·값이 틀리거나 본문을 해석하지 못함. `extraMessage` = `문구 - 칸 이름` |
| `1001` | 401 | 인증 실패 | 하위로 넘기는 요청의 JWT가 없음·형식 오류·중복, 서명·알고리즘·만료·클레임 검사 실패. 또는 로그인 거절. 사유는 응답에 넣지 않음 (`extraMessage` = 문구). 조건 전체 = [authentication.md](authentication.md) 3절 |
| `1002` | 403 | 접근 거부 | 인증됐지만 해당 API 접근 권한이 없음. 세션 쿠키로 온 POST나 웹소켓에 `Origin`이 없음 |
| `1003` | 404 | API를 찾을 수 없음 | 등록되지 않은 API이거나 매칭되는 경로가 없음. 또는 예약 경로 요청: 경로의 첫 조각(디코딩·경로 매개변수 `;…` 제거, 대소문자 무시)이 `admin`·`api`·`metrics`이거나, 조각 중에 `.`·`..` 또는 디코딩하면 `/`·`\`가 되는 조각(`%2F`·`%5C`)이 있음 → 하위로 전달하지 않음 (ADR-024). 업무상 그런 경로가 필요한 하위 API는 이 규칙에 걸림 |
| `1004` | 429 | 사용량 제한 초과 | API별 사용량 제한(API 전체 한도) 초과. Redis 장애로 한도를 확인하지 못할 때는 반환하지 않음 |
| `1005` | 503 | 대상 서비스 이용 불가 | 하위 서비스에 연결을 맺지 못함, 로그인 때 common을 쓸 수 없음. 서킷 브레이커 열림과 사용자 조회 실패는 미구현. `extraMessage` = 문구 (내부 주소를 넣지 않음) |
| `1006` | 504 | 대상 서비스 응답 시간 초과 | 하위 요청 전체 130초 초과, 로그인 때 common 응답 5초 초과. 사용자 조회 시간 초과는 미구현. `extraMessage` = 문구 |
| `1008` | 503 | 게이트웨이 정책 미적재 | 라우트를 DB에서 가져오는 설정인데 기동한 뒤 아직 한 번도 적재하지 못함 (DB 장애, 잘못된 행). 게이트웨이 자체 상태이고 하위 서비스 장애는 `1005` |
| `1009` | 4xx (원래 상태) | 요청을 처리할 수 없음 | 게이트웨이가 요청 형식·메서드 때문에 거절함 (예: 허용되지 않은 메서드 405, 지원하지 않는 형식 415). HTTP 상태는 원래 값 그대로, `extraMessage` = 문구 (거절 사유 원문은 넣지 않음). 관리 API 칸 검증 오류는 `0001`·`0003` |
| `9999` | 500 | 시스템 오류 | 게이트웨이 내부 오류, 하위 서비스에 요청을 보내던 중이나 보낸 뒤 연결이 끊김. `extraMessage` = 예외 원문 (기존 MSA와 같음). 서버 로그에도 ERROR + 스택이 남음 (응답 헤더 `trace_id`로 찾음, [runbook.md](runbook.md) 5-1절) |

연결 실패(`1005`)와 시간 초과(`1006`)는 다릅니다. 연결 실패는 대상 서비스와 연결을 맺지 못한 것이라 요청이 전달되지 않았습니다. 시간 초과는 연결됐지만 정한 시간 안에 답이 오지 않은 것이라, 서비스 안에서는 처리가 끝났을 수 있습니다. 연결된 뒤에 끊긴 경우(`9999`)도 처리 여부를 알 수 없습니다. 하위 서비스가 직접 준 503도 있어 상태 코드만으로는 원인을 가려낼 수 없으므로, 부르는 쪽은 위 "하위 서비스 호출" 표대로 합니다.

인증 실패(401)를 포함해 게이트웨이가 거절하는 응답은 모두 위 공통 응답 형식(`ApiResponse`)으로 통일합니다. 기존 common·auth 서비스의 JWT 필터는 401에 `ApiResponse` 없이 오류 칸만 내려 보내므로, 게이트웨이를 거친 401은 기존 401과 본문 모양이 다릅니다.

이 표는 게이트웨이가 직접 반환하는 오류에 적용합니다. 하위 서비스가 반환한 응답은 게이트웨이가 오류 코드나 응답 본문을 바꾸지 않고 전달합니다.

## DB 표

게이트웨이는 라우트 목록·역할별 권한·정책을 PostgreSQL 독립 스키마 `tagw`의 표 3개에 저장합니다. 요청 경로는 DB를 읽지 않고, 메모리에 적재한 정책을 씁니다.

| 표 | 내용 | 한 행의 뜻 |
|---|---|---|
| `tagw.apis` | 게이트웨이가 받을 메서드·경로와 전달할 하위 서비스 | 라우트 1개 (서비스 단위 또는 API 단위) |
| `tagw.api_authorities` | 라우트를 쓸 수 있는 역할 (역할↔라우트 N:N) | 라우트 1개 × 역할 1개 |
| `tagw.api_policies` | 라우트별 사용량 제한·타임아웃·서킷 브레이커 | 라우트 1개의 정책 (활성 행은 라우트당 1개) |

### 공통 규칙

- 키: `id bigint generated by default as identity`
- 등록/수정 기록 칸: `created_by varchar(20)`·`created_at timestamp`·`last_modified_by varchar(20)`·`last_modified_at timestamp`. 로그인 아이디는 검증된 신원에서 채우고, 시각은 기존 서비스의 표와 같이 한국 시각으로 저장합니다.
- 취소: `cancel_yn varchar(1)` (`Y`/`N`). 행을 지우지 않고 `Y`로 바꿉니다.
- 팀 DDL 관례에 따라 컬럼 `NULL`·`NOT NULL`·`CHECK`와 FK를 두지 않습니다. 필수값, `Y`/`N` 값, 활성 행의 `cancel_yn = 'N'` 입력은 관리 API가 검증합니다 (미구현, P4-2).
- 동시 수정: 마지막 저장 우선. `version` 칼럼이 없어서 같은 행을 동시에 수정하면 뒤에 커밋한 값이 남습니다.
- 스키마: SQL과 `@Table`에 `tagw.`을 직접 적습니다 (`tagw`는 기본 `search_path`에 없음).

### `tagw.apis`

| 칸 | 자료형 | 뜻 |
|---|---|---|
| `api_identification` | `varchar(10)` | 라우트 식별자. `API` + 숫자 7자리 (`API0000001`), 등록할 때 입력 |
| `api_name` | `varchar(200)` | 관리 화면에 표시할 이름 |
| `http_method` | `varchar(10)` | HTTP 메서드. 서비스 단위는 `ALL` |
| `request_path` | `varchar(255)` | 게이트웨이가 받을 요청 경로. `/app/<service_name>/`으로 시작 |
| `service_name` | `varchar(100)` | 전달할 하위 서비스 이름 (주소 `http://<서비스명>:8000`) |

- 인덱스: `apis_ix01 (api_identification)`, `apis_ux01 UNIQUE (http_method, request_path) WHERE cancel_yn = 'N'`
- 하위 서비스 경로는 `request_path`에서 앞의 두 칸(`/app/<서비스>`)을 뗀 값이라 따로 저장하지 않습니다.
- 등록 단위는 두 가지입니다 (ADR-036).

  | 단위 | `http_method` | `request_path` | 역할을 연결하면 |
  |---|---|---|---|
  | 서비스 | `ALL` | `/app/bond-order/**` | 서비스 전체를 쓸 수 있음 |
  | API | `POST` | `/app/bond-order/api/bond-order/register` | 그 API만 쓸 수 있음 |

- 한 서비스에는 둘 중 한 방식만 둡니다. 섞이면 API 행을 취소했을 때 요청이 권한이 더 넓은 서비스 행으로 넘어갑니다. DDL로는 막을 수 없어 등록할 때(미구현, P4)와 적재할 때 애플리케이션이 확인합니다.
- 적재할 때의 규칙입니다. 활성 행(`cancel_yn = 'N'`)이 하나라도 어긋나면 목록 전체를 바꾸지 않고, 행의 `id`와 이유를 로그에 남깁니다 (`RouteDomainService`, ADR-039).
  - 활성 행이 1개 이상이고, 위 칸 다섯 개 중 `api_name`을 뺀 네 개에 값이 있음
  - `api_identification`은 `API`와 숫자 7자리이고 서로 겹치지 않음
  - `service_name`은 소문자, 숫자, `-`만 쓰고 소문자로 시작함 (63자까지). 게이트웨이 자신인 `localhost`, `api-gateway`는 쓸 수 없음
  - 서비스 단위의 경로는 정확히 `/app/<service_name>/**`
  - API 단위의 메서드는 표준 HTTP 메서드(대문자)이고, 경로의 각 칸은 영문자, 숫자, `.`, `_`, `~`, `-`로 된 글자이거나 `{변수}` 하나임. `*`, `%`, 정규식 변수, 끝의 `/`는 쓸 수 없고, 한 경로에 같은 변수 이름을 두 번 쓸 수 없음
  - 변수 이름만 다른 같은 메서드와 경로(`/{id}`, `/{no}`)를 함께 두지 않음
- 경로가 겹치면 더 구체적인 라우트가 먼저입니다 (`/scroll`이 `/{id}`보다 먼저). 행을 넣은 순서와는 관계없습니다.

### `tagw.api_authorities`

| 칸 | 자료형 | 뜻 |
|---|---|---|
| `api_id` | `bigint` | `tagw.apis.id` |
| `role_id` | `bigint` | 기존 역할 표 `trg.roles.id` |

- 인덱스: `api_authorities_ix01 (role_id)`, `api_authorities_ux01 UNIQUE (api_id, role_id) WHERE cancel_yn = 'N'`
- 사용자에게 직접 API를 허용하는 표는 없습니다. 권한은 역할로만 줍니다.

### `tagw.api_policies`

| 칸 | 자료형 | 뜻 |
|---|---|---|
| `api_id` | `bigint` | `tagw.apis.id` |
| `rate_limit_enabled` | `varchar(1)` | 사용량 제한 사용 여부 `Y`/`N` |
| `rate_limit_requests` | `integer` | 시간 창 안의 허용 요청 수 (라우트 전체 기준) |
| `rate_limit_window_seconds` | `integer` | 사용량 제한 시간 창 (초) |
| `timeout_ms` | `integer` | 요청 전체 제한 시간 (ms). 비어 있으면 공통값(`gateway.route.timeout`), 0과 음수는 거절 |
| `circuit_breaker_enabled` | `varchar(1)` | 서킷 브레이커 사용 여부 `Y`/`N` |
| `circuit_failure_threshold` | `integer` | 서킷을 여는 실패 기준 |
| `circuit_open_duration_seconds` | `integer` | 서킷을 열어 두는 시간 (초) |
| `circuit_half_open_calls` | `integer` | 반열림 상태에서 허용할 테스트 호출 수 |

- 인덱스: `api_policies_ux01 UNIQUE (api_id) WHERE cancel_yn = 'N'`
- 사용량 제한은 라우트별 전체 한도입니다. 사용자별 한도 칸은 없습니다.

### DDL

```sql
CREATE SCHEMA IF NOT EXISTS tagw;

CREATE TABLE IF NOT EXISTS tagw.apis
(
    id                 bigint generated by default as identity primary key,
    created_by         varchar(20),
    created_at         timestamp,
    last_modified_by   varchar(20),
    last_modified_at   timestamp,
    cancel_yn          varchar(1),
    api_identification varchar(10),
    api_name           varchar(200),
    http_method        varchar(10),
    request_path       varchar(255),
    service_name       varchar(100)
);
CREATE INDEX IF NOT EXISTS apis_ix01 ON tagw.apis (api_identification);
CREATE UNIQUE INDEX IF NOT EXISTS apis_ux01 ON tagw.apis (http_method, request_path) WHERE cancel_yn = 'N';

CREATE TABLE IF NOT EXISTS tagw.api_authorities
(
    id               bigint generated by default as identity primary key,
    created_by       varchar(20),
    created_at       timestamp,
    last_modified_by varchar(20),
    last_modified_at timestamp,
    cancel_yn        varchar(1),
    api_id           bigint,
    role_id          bigint
);
CREATE INDEX IF NOT EXISTS api_authorities_ix01 ON tagw.api_authorities (role_id);
CREATE UNIQUE INDEX IF NOT EXISTS api_authorities_ux01 ON tagw.api_authorities (api_id, role_id) WHERE cancel_yn = 'N';

CREATE TABLE IF NOT EXISTS tagw.api_policies
(
    id                            bigint generated by default as identity primary key,
    created_by                    varchar(20),
    created_at                    timestamp,
    last_modified_by              varchar(20),
    last_modified_at              timestamp,
    cancel_yn                     varchar(1),
    api_id                        bigint,
    rate_limit_enabled            varchar(1),
    rate_limit_requests           integer,
    rate_limit_window_seconds     integer,
    timeout_ms                    integer,
    circuit_breaker_enabled       varchar(1),
    circuit_failure_threshold     integer,
    circuit_open_duration_seconds integer,
    circuit_half_open_calls       integer
);
CREATE UNIQUE INDEX IF NOT EXISTS api_policies_ux01 ON tagw.api_policies (api_id) WHERE cancel_yn = 'N';

GRANT USAGE ON SCHEMA tagw TO <APP_ROLE>;
GRANT SELECT, INSERT, UPDATE ON tagw.apis, tagw.api_authorities, tagw.api_policies TO <APP_ROLE>;
```

- `<APP_ROLE>`은 다른 서비스와 같은 DB 계정(`DB_USER`)입니다. 행을 지우지 않으므로 DELETE 권한은 주지 않습니다.
- 스키마를 만들 수 있는 계정으로 한 트랜잭션에서 실행합니다. 초기 데이터(DML)는 없습니다. 칸 설명(COMMENT)을 포함한 전체 SQL은 `docs/proposals/api_gateway_schema_draft.sql`에 있습니다.
