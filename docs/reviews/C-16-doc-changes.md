# C-16 문서 바꾼 곳

- 참고 기준을 다시 정하면서 고친 문장의 "전, 후, 근거". 기준과 예외 = ADR-018
- 용어만 맞춘 줄, 링크만 바꾼 줄은 넣지 않음. 긴 문장은 앞부분만 적음
- 개수는 "하나은행, 산업은행(kdb)" 순서의 "그렇게 쓰는 파일 / 전체"임

## 1. ADR (63곳)

| 문서 | 전 | 후 | 근거 |
|---|---|---|---|
| `docs/adr/README.md` | 결정이 바뀌면 이전 ADR을 고쳐 쓰지 않음 → 새 ADR을 쓰고 이전 ADR 상태를 "대체됨 (ADR-xxx)"으로 바꿈 | ADR에는 지금 유효한 결정만 둠. 이전 내용은 Git 이력으로 봄 / 같은 주제의 결정이 바뀌면 그 ADR을 고침. 새 ADR은 주제가 새로울 때만 씀 / 다른 결정으로 바뀌었거나 이 모듈이 정할 일이 아닌 ADR은 지움. 지우기 전에 아직 유효한 내용을 옮기고 링크를 고침 / 지운 번호는 다시 쓰지 않고, 목록 아래에 번호와 옮겨 간 곳을 한 줄로 적음 / 삭제는 사용자 확인 뒤에 함 | ADR 규칙 변경 (사용자 결정) |
| `docs/adr/README.md` | 기각 (Rejected) · 검토했으나 택하지 않음 (기록으로 남김) · / · 대체됨 (Superseded) · 다른 ADR로 바뀜 → 어느 ADR인지 적음 | (삭제) | ADR 규칙 변경 (사용자 결정). 기각하거나 바뀐 ADR은 지우므로 두 상태를 쓰지 않음 |
| `docs/adr/README.md` | 상태 · 제안 / 채택 / 기각 / 대체됨 (ADR-xxx) | 상태 · 제안 / 채택 | ADR 규칙 변경 (사용자 결정) |
| `docs/adr/README.md` | 목록에 ADR-007, 009, 021, 023, 026 | 목록에서 빼고, 번호와 옮겨 간 곳을 목록 아래에 한 줄씩 적음 | 다른 ADR로 바뀐 것 3개, 기각한 것 2개 (사용자 승인) |
| `docs/adr/ADR-002-db-access.md` | `application/service`(트랜잭션 경계, `TransactionalOperator`) | `application/service`(트랜잭션 경계, `@Transactional`) | application service의 `@Transactional` 하나은행 123/148, kdb 163/176. 53행: `Mono`를 돌려주는 메서드에도 쓸 수 있음(가정) → P4-2에서 테스트로 확인 |
| `docs/adr/ADR-003-standalone-gateway.md` | (1/8까지, ADR-007) | (전환 전까지. 연결 범위 = ADR-032) | ADR-007은 ADR-032로 바뀜 |
| `docs/adr/ADR-013-rate-limit-redis-failure.md` | 1/8까지 조회 API만, 개발 서버만 (ADR-007) | 연결 범위는 조회와 주문을 구분하지 않는 서비스 단위임 (ADR-032) | ADR-007은 ADR-032로 바뀜 |
| `docs/adr/ADR-013-rate-limit-redis-failure.md` | Redis 장애 동안 한도 보호 없음 (1/8 범위 = 조회 API·개발 서버라 영향 작음, 추론) | Redis 장애 동안 한도 보호 없음. 주문도 연결되므로(ADR-032) 영향은 P4-7에서 다시 봄 | "조회 API만"이라는 전제가 ADR-032로 바뀜 |
| `docs/adr/ADR-013-rate-limit-redis-failure.md` | 주문·CUD API 연결 전 (ADR-007 재검토와 같은 시점) → D(API별 선택) 검토 | P4-7을 시작할 때 → 주문도 연결되므로(ADR-032) D(API별 선택) 검토 | 같은 전제가 바뀜 |
| `docs/adr/ADR-013-rate-limit-redis-failure.md` | 확인됨(소스, 저장소 기존 모듈 소스 기준): Redis 장애 처리 관례 없음. 참고 모듈은 예외 전파·타임아웃 미설정, 타임아웃을 명시한 모듈은 500ms(`bond_algorithm`)·50ms(`market_indicator_management`) | 확인됨(소스): Redis 장애 처리와 타임아웃 설정은 기존 패턴이 없음. 하나은행과 산업은행 저장소의 설정 파일에 타임아웃 설정 0개 | 선례로 든 두 모듈의 설정은 참고 기준에 맞지 않음. 하나은행과 kdb 설정에 0개 |
| `docs/adr/ADR-013-rate-limit-redis-failure.md` | 값은 P4-6·P4-7 설정 때 정함 (선례 50~500ms) | 값은 P4-6·P4-7 설정 때 정함 | 위와 같음 |
| `docs/adr/ADR-013-rate-limit-redis-failure.md` | `bond_algorithm`·`market_indicator_management` `application*.properties` (Redis 타임아웃 선례) | (삭제) | 위와 같음 |
| `docs/adr/ADR-025-test-no-outbound.md` | (src/main 설정에 라우트 없음, ADR-007) | (`src/main`의 기본 설정에는 라우트가 없음) | 지운 ADR 링크 |
| `docs/adr/ADR-016-cors-web-filter.md` | 허용 origin 패턴 = 설정 `gateway.cors.allowed-origin-patterns` (쉼표 목록, 지금 값 `*`). 코드에 기본값을 두지 않음 → 대체됨 (ADR-021, 12/16): starter처럼 코드에 `*` | 허용하는 화면 주소는 설정에 적은 것만 (ADR-038) | 옛 문장 삭제. 지금 결정은 ADR-038 |
| `docs/adr/ADR-016-cors-web-filter.md` | 모든 origin + credentials 허용 위험은 그대로 (Q16 미결, 운영 전에 다시 봄) → 허용한 화면 주소만 받음 (ADR-038) | (삭제) | 옛 문장 삭제 (ADR-038로 해결됨) |
| `docs/adr/ADR-016-cors-web-filter.md` | `application.properties`의 값은 모든 프로필에 함께 적용됨 (ADR-021로 설정이 없어짐) | (삭제) | 옛 문장 삭제 |
| `docs/adr/ADR-038-allowed-screen-origins.md` | (ADR-016, ADR-021) | (starter `WebMvcAutoConfiguration.java` 35~41행의 `allowedOriginPatterns("*")`) | ADR-021의 근거를 옮김 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | ADR-023은 키 값을 기존 common·auth처럼 설정 파일에 두되, 키 줄만 `jwt-key-<프로필>.properties`로 나눠 `spring.config.import`로 읽고 그 파일만 Git에서 뺌 (Git 처리 ①) / P3-1 구현 뒤 사용자 의견: 기존 MSA와 패턴을 똑같이 맞추는 편이 좋음 → 키를 `application-<프로필>.properties`에 직접 둠 / 확인됨(소 … | 게이트웨이는 common(HS512)과 auth(HS256)가 발급한 JWT의 서명을 확인하므로 두 발급처의 서명 키가 필요함 / 확인됨(소스): common·auth는 키를 모든 프로필 `application*.properties`에 직접 적고 별도 키 파일·`spring.config.import`가 없음. 두 모듈의 설정 파일은 한글이 없는 ASCII. helm deployment에도 JWT용 e … | ADR-023에서 아직 유효한 내용을 옮김 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | 한 번 Git 커밋에 들어간 키는 이력에서 지우기 어려움 | 한 번 Git 커밋에 들어간 키는 이력에서 지우기 어려움 / 같은 키가 이미 common·auth 설정 파일로 SVN에 있음 → 게이트웨이에 적어도 노출 범위가 늘지 않음 | ADR-023에서 아직 유효한 내용을 옮김 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | ## 4. 결정 (Decision) | ### C. 환경 변수 + Kubernetes Secret / 장점: 키가 소스와 SVN 이력에 없음, 키 교체 = Secret 변경 + 재시작 / 단점: 인프라에 Secret 생성과 deployment env 추가를 따로 요청해야 함, 기존과 방식이 다름 / ## 4. 결정 (Decision) | ADR-023에서 아직 유효한 내용을 옮김 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | B 채택. ADR-023의 "키 값은 설정 파일에" 결정은 유지하고, "키 줄만 별도 파일·키 파일만 Git 제외" 부분을 이 결정으로 바꿈 | B 채택 | 지운 ADR 링크 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | 설정 키 이름은 ADR-023 보완 그대로 발급처별 (`jwt.common.secret`, P3-2에서 `jwt.auth.secret`). common·auth의 | 설정 키는 발급처별로 나눔 (`jwt.common.secret`, `jwt.auth.secret`). 값이 같아도 칸은 따로 두고, 운영 키가 같다고 가정하지 않음 (모듈 `CLAUDE.md` 3절). common·auth의 | ADR-023에서 아직 유효한 내용을 옮김 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | `jwt-key-<프로필>.properties`와 `spring.config.import` 줄은 지움 | (삭제) | 키 파일을 나누지 않으므로 필요 없는 문장 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | 키가 없거나 비었거나 UTF-8 64바이트 미만이면 기동 실패는 그대로 (ADR-023 보완, `JwtConfig`) | 키가 없거나 비었거나 최소 길이(HS512 64바이트, HS256 32바이트)보다 짧으면 다른 값으로 대신하지 않고 기동 실패 (`JwtConfig`) / 실제 키 값은 사용자가 넣고, 테스트는 테스트 리소스의 가짜 키를 씀. 새로 받은 Git 사본에서도 테스트가 통과함 | ADR-023에서 아직 유효한 내용을 옮김. 최소 길이는 `JwtConfig` 주석과 맞춤 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | ADR-023 남은 위험 그대로 (키 교체 = 세 모듈 동시, 운영 환경 변수 덮어쓰기 여부 모름) | 키 교체 = common, auth, 게이트웨이를 함께 고쳐 배포. 한쪽만 바꾸면 게이트웨이가 그 발급처 토큰을 모두 거절함 (`guide/runbook.md`) / 운영에서 환경 변수로 키를 덮어쓰는지 모름 (Q1) / prod 키 값이 소스 반입 묶음에 들어감 (기존 common·auth와 같음) | ADR-023에서 아직 유효한 내용을 옮김 |
| `docs/adr/ADR-029-jwt-key-in-profile-properties.md` | ADR29-004 | ADR29-005 · 키 없음, 빈 값, 63바이트 · 기동 실패, 문구에 키 이름만 · 통과 (로컬 12/22 `JwtConfigTest`) · / · ADR29-004 | ADR-023에서 아직 유효한 내용을 옮김 |
| `docs/adr/ADR-028-jwt-global-filter.md` | 기존 결정 정합: ADR-026(제안) "표시 없는 경로는 인증", ADR-024 전역 필터 선례 | 표시가 없는 경로는 모두 인증함. 예약 경로 필터(ADR-024)도 전역 필터임 | 지운 ADR 링크 |
| `docs/adr/ADR-028-jwt-global-filter.md` | 인증 생략 경로는 만들지 않음 (ADR-026 채택 때 필터 맨 앞 한 곳에 라우트 metadata 분기를 추가하는 방식만 정해 둠) | 인증 생략 경로는 만들지 않음. 필요해지면 필터 맨 앞 한 곳에서 라우트 metadata로 표시한 경로만 건너뜀. SDK 로그인은 게이트웨이의 API라 이 필터를 거치지 않음 (ADR-033) | 지운 ADR 링크 |
| `docs/adr/ADR-012-user-lookup-cache-location.md` | 다른 서버 조회 결과를 인스턴스 메모리에 TTL로 보관한 선례: `risk_management/…/EvaluationService.java:302-325` (`ConcurrentHashMap`, 60초, 찾지 못한 결과는 보관 안 함) / 참고 모듈의 Redis 사용은 동기 `RedisTemplate`, 오류 대체 없음, 타임아웃 미설정 (`MarketIndicatorCacheReaderImpl.ja …` | 조회 결과를 인스턴스 메모리에 보관하는 기존 패턴은 있음: `krx_bond_interface`의 `InterfaceTypeReaderImpl` (하나은행과 산업은행 저장소가 같음). 만료 시간(TTL)을 두는 것은 없음 → 게이트웨이가 정함 / 기존 서비스의 Redis 사용은 동기 `RedisTemplate`, 오류 대체 없음, 타임아웃 미설정 (`bond_market_making_order`의  … | TTL 선례로 든 코드와 `MarketIndicatorCacheReaderImpl`은 참고 기준에 맞지 않음 |
| `docs/adr/ADR-012-user-lookup-cache-location.md` | 장점: Redis 장애와 무관, 선례 있음, 단순 | 장점: Redis 장애와 무관, 메모리에 보관하는 기존 패턴이 있음 (TTL은 없음), 단순 | 위와 같음 |
| `docs/adr/ADR-012-user-lookup-cache-location.md` | `risk_management/src/main/java/com/tradegene/risk_management/commandservice/application/service/EvaluationService.java` | `krx_bond_interface`의 `InterfaceTypeReaderImpl` (메모리 보관) | 위와 같음 |
| `docs/adr/ADR-014-error-code-supplement.md` | # ADR-014 오류 코드 보완 — 범용 코드는 starter 값 재사용, 게이트웨이 고유 상황은 1xxx | # ADR-014 오류 코드 보완 — 범용 오류와 업무 규칙 위반은 starter 값 재사용, 게이트웨이 고유 상황은 1xxx | 업무 규칙 위반을 `0002`로 던지는 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/adr/ADR-014-error-code-supplement.md` | ### C. 중복 등록 = `0002`(400) 재사용 / 장점: 기존 모듈 관례와 같음 / 단점: `0002` 문구가 "유효하지 않은 거래입니다"라 API 등록 중복과 뜻이 맞지 않음 | ### C. 중복 등록에 새 코드 `1007`(409)을 씀 / 장점: 문구가 "이미 등록되어 있습니다"라 뜻이 분명함 / 단점: 기존 서비스는 업무 규칙 위반을 모두 `0002`(400)로 답함 (도메인 서비스 하나은행 67/140, 산업은행 84/215). 409를 쓰는 곳은 없음 | 업무 규칙 위반을 `0002`로 던지는 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/adr/ADR-014-error-code-supplement.md` | `0003` · 400 · 입력값 형식·값 오류 (관리 API, 본문 해석 실패 포함) · starter 값 재사용 · / · `1007` · 409 · 중복 등록 (같은 활성 키가 이미 있음, 예: 같은 `http_method`·`request_path`) · 게이트웨이 전용 | `0002` · 400 · 업무 규칙 위반 (관리 API. 예: 같은 `http_method`·`request_path`의 활성 행이 이미 있음) · starter 값 재사용 · / · `0003` · 400 · 입력값 형식·값 오류 (관리 API, 본문 해석 실패 포함) · starter 값 재사용 | 업무 규칙 위반을 `0002`로 던지는 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/adr/ADR-014-error-code-supplement.md` | `9999`의 `extraMessage`에는 예외 문구를 넣지 않음 (starter `RestErrorHandler`와 다름). 원인은 서버 로그에서 `trace_id`로 찾음 → 대체됨 (ADR-020, 12/16): starter와 같게 예외 원문 / `0001`·`0003`의 `extraMessage`에는 문제가 된 칸 이름만 넣음 → 대체됨 (ADR-019, 12/16): starter와 같게 … | `extraMessage`는 starter와 같게 예외 문구임. `9999`는 예외 원문 (ADR-020), `0001`과 `0003`은 `오류 문구 - 칸`, `0002`는 `오류 문구 - 문장` (ADR-019) / `0002`의 문구는 "유효하지 않은 거래입니다."라 등록 중복과 덜 맞음 → 뒤에 붙는 문장으로 무엇이 잘못됐는지 알림 | 옛 문장 삭제, 업무 규칙 위반을 `0002`로 던지는 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/adr/ADR-014-error-code-supplement.md` | `0002`·`0004`는 쓰지 않음 | 인증, 접근 거부 등 나머지 1xxx는 그대로임. common이 로그인을 거절하며 준 `0002`는 지금처럼 `1001`로 바꿔 답함 (ADR-033) / `0004`는 쓰지 않음. `1007`은 쓰다가 없앤 번호라 다시 쓰지 않음 | 업무 규칙 위반을 `0002`로 던지는 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/adr/ADR-014-error-code-supplement.md` | 409는 기존 모듈에 선례가 없는 HTTP 상태임 (기존 패턴과 다름, 이 ADR이 사유 기록) | 업무 규칙 위반은 모두 같은 코드라, 부르는 쪽은 `extraMessage`를 읽어야 무엇이 잘못됐는지 알 수 있음 (기존 서비스와 같음) | 업무 규칙 위반을 `0002`로 던지는 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/adr/ADR-014-error-code-supplement.md` | 409, `errorCode` = `1007` · 미확인 (#16) | 400, `errorCode` = `0002` · 미확인 (#16) | 업무 규칙 위반을 `0002`로 던지는 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/adr/ADR-010, 011, 014, 016, 017, 019, 034` | 취소선으로 남은 옛 문장 | 삭제하고 지금 결정만 남김 | ADR에는 지금 유효한 결정만 둠 (새 규칙) |
| `docs/adr/ADR-039-route-source.md` | 적재 코드를 나누는 곳 / `RouteDomainService.load()`: 조회, 검증, 순서 정하기, 목록 교체나 비교 | 적재 코드를 나누는 곳 / `RouteDomainService.load()`: 조회, 검증, 순서 정하기, 목록 교체. `compare`이면 `RouteReader`로 설정 파일의 라우트를 읽어 비교함 / `RouteCacheStore`: 받은 목록으로 바꾸기만 함 | 라우트 비교를 Store에서 도메인 서비스로 옮김 (커밋 6) |
| `docs/adr/ADR-039-route-source.md` | 참고한 모듈(`common`, `bond_market_making_order`, `risk_management`)에서 상태 필드를 둔 application service는 `risk_management`의 2개(`EvaluationService`, `EvaluationMidPriceService`)이고, 직접 `subscribe`해 차례로 실행하는 것은 없음 | application service가 상태 필드를 두고 직접 `subscribe`해 차례로 실행하는 것은 없음 | 근거로 든 클래스 2개가 참고 기준에 맞지 않음 |
| `docs/adr/ADR-039-route-source.md` | 한 메서드 안에 구역 주석 1~5가 있음 · `RouteDomainService`는 2번이 `load()`에, 3~5번이 `_apply`에 있음. `RouteService`에는 구역 주석이 없음 · 조회와 그 뒤의 처리가 다른 스레드에서 실행됨. `RouteService`에는 나눌 단계가 없음 | 한 메서드 안에 구역 주석 1~5가 있음 · `RouteDomainService`는 2번이 `load()`에, 3~5번이 `_apply`에 있음 · 조회와 그 뒤의 처리가 다른 스레드에서 실행됨 | `RouteService`에도 구역 주석을 넣음 (커밋 7) |
| `docs/adr/ADR-039-route-source.md` | 도메인 서비스는 `@RequiredArgsConstructor`로 주입받음 · `RouteDomainService`는 생성자를 직접 씀 (선례는 `data_management` 2개, `market_indicator_management` 1개) · 조회 제한 시간을 `@Value` 생성자 인자로 받음. 필드에 `@Value`를 붙이는 것은 금지돼 있음 | (삭제) | `@RequiredArgsConstructor`와 `@Value` 필드로 고쳐 다른 점이 없어짐 (커밋 1). 선례로 든 클래스 3개는 참고 기준에 맞지 않음 |
| `docs/adr/ADR-039-route-source.md` | 설정 값에 따른 분기는 서비스 안에서 문자열로 함 (`bond_market_making_order`의 `activeProfiles.contains("prod")`) · `RouteSourceCode` enum을 빈으로 만들어 클래스 4개가 씀 · 설정 값이 틀리면 기동할 때 한곳에서 거절하고, 나머지는 정해진 3가지만 다룸 (ADR-018의 enum 예외) | (삭제) | enum을 `Code` 상수로 고쳐 다른 점이 없어짐 (커밋 3) |
| `docs/adr/ADR-039-route-source.md` | 참고한 모듈(`common`, `bond_market_making_order`, `risk_management`)의 Store는 저장만 하고 구현 클래스에 보조 메서드가 없음 · `RouteCacheStore`에 `compare`(다르면 `DomainException`)와 `isLoaded`가 있고, 구현 클래스에 상태 필드 3개, `synchronized`, 보조 메서드 4개가 있음 · 설정 파일의 … | Store는 저장만 하고 구현 클래스에 보조 메서드가 없음 · `RouteCacheStore`에 `isLoaded`가 있고, 구현 클래스에 상태 필드 3개, `synchronized`, 모양을 바꾸는 보조 메서드 2개가 있음 · 적재 상태를 구현 클래스만 알고, 라우트를 Spring Cloud Gateway의 모양(`RouteDefinition`)으로 바꿔야 함 | 비교와 `DomainException`을 도메인 서비스로 옮김 (커밋 6) |
| `docs/adr/ADR-039-route-source.md` | 기동할 때 읽는 것은 `@EventListener(ApplicationReadyEvent.class)` · `RouteLoadRunner`(`ApplicationRunner`)가 성공할 때까지 5초마다 다시 함 · DB가 없어도 기동하고, DB가 돌아오면 재시작 없이 켜져야 함 | 기동할 때 한 번 읽음 (`krx_bond_interface`의 `InterfaceTypeReaderImpl` 84행, `@EventListener(ApplicationReadyEvent.class)`) · 같은 이벤트에서 시작하고, 성공할 때까지 5초마다 다시 함 (`RouteLoadRunner`) · DB가 없어도 기동하고, DB가 돌아오면 재시작 없이 켜져야 함 | `ApplicationRunner`를 기존과 같은 이벤트로 바꿈 (커밋 5) |
| `docs/adr/ADR-018-java-code-conventions.md` | 제목과 원칙: 기존 MSA 계층별 모양 채택 + ArchUnit 일부 강제 | 기존 패턴을 그대로 따르고, WebFlux 때문에 안 되는 것만 예외 | 사용자 결정 |
| `docs/adr/ADR-018-java-code-conventions.md` | 기준 모듈(`bond_market_making_order`, `risk_management`)과 starter의 관례 | 하나은행과 kdb가 먼저, 그다음 woori에서 참고 기준에 맞는 줄 | 사용자 결정 |
| `docs/adr/ADR-018-java-code-conventions.md` | `@Value` 필드 주입 금지 | `@Value` 필드로 받음 | 필드로 받는 파일 하나은행 12, kdb 7 / 생성자나 인자 0, 2 |
| `docs/adr/ADR-018-java-code-conventions.md` | record는 다른 클래스 안의 작은 중첩 값 묶음만 허용 | record를 쓰지 않음 | 0개, 0개 |
| `docs/adr/ADR-018-java-code-conventions.md` | `domain.code`는 상수만 (승인된 enum 3개 예외) | 예외 없음 | enum 0/27, 0/27 |
| `docs/adr/ADR-018-java-code-conventions.md` | (없음) | 승인된 예외 8가지와 이유, `MapperUtil`의 대체값 금지 예외, 기존에 없는 기능 4가지 | 하나은행과 kdb 전체 비교, 사용자 결정 1B·2A, 메서드 설명 주석의 예외 승인 |
| `docs/adr/ADR-018-java-code-conventions.md` | application service 35개 중 34개가 같음 (예외 `EvaluationMidPriceService`) | 개수와 예외를 `code-conventions.md` 97행으로 옮김 | 예외로 든 클래스가 참고 기준에 맞지 않음 |
| `docs/adr/ADR-018-java-code-conventions.md` | (없음) | `@Slf4j`는 로그를 쓰지 않아도 서비스에 붙임. 주입 필드 사이에 빈 줄을 두지 않음 | 도메인 99/135, 178/212. application 111/144, 132/176. 필드 132/135, 183/188 |
| `docs/adr/ADR-018-java-code-conventions.md` | 도메인 99/135, 178/212. application 111/144, 132/176 | 도메인 103/140, 178/212. application 115/148, 132/176 | 같은 범위로 다시 셈 |
| `docs/adr/ADR-018-java-code-conventions.md` | 주입 필드 · 사이에 빈 줄을 두지 않음 · 서비스 132/135, 183/188 | 주입 필드 · 필드마다 빈 줄을 두지 않음 · 모든 필드 사이에 빈 줄을 둔 서비스 3/192, 5/254 (주입 필드가 2개 이상인 것 가운데). 전혀 없음 130, 174. 종류별로 묶어 사이에만 둠 59, 75 | 같은 범위로 다시 셈 |
| `docs/adr/ADR-018-java-code-conventions.md` | 옮기는 곳마다 모든 칸이 채워지는지 `DtoCopyTest`가 확인함 | 로그인 응답(`UserController`)은 비었는지 검사하지 않음. 칸이 비면 200에 빈 값이 나감 / 옮기는 곳마다 모든 칸이 채워지는지 `DtoCopyTest`가 확인함 | `UserController` 72~76행 |
| `docs/adr/ADR-018-java-code-conventions.md` | (없음) | `DB_URL`, `DB_USER`, auth 발급자 값 안에 풀리지 않는 `${…}`가 있으면 오류 문구에 그 값이 나올 수 있음 | `@Value`의 동작 |
| `docs/adr/ADR-031-auth-issuer-in-profile-properties.md` | 오류 문구에는 설정 키 이름만 (`JwtConfig`) | 오류 문구에는 설정 키 이름만 (`JwtConfig`). 값 안에 풀리지 않는 `${…}`가 있을 때는 Spring의 문구에 값이 나올 수 있음 | `JwtConfig` 70행 |
| `docs/adr/ADR-017-framework-client-error-code.md` | `errorCode` = `1009`, `extraMessage` null, 사유 문구 없음 | `errorCode` = `1009`, `extraMessage` = `1009` 오류 문구, 사유 문구 없음 | 같은 문서 4절 |
| `docs/adr/ADR-019-shared-exception-package.md` | ADR-014 4절 "`0001`·`0003`의 `extraMessage`에는 칸 이름만"과 ADR-017 4절 "`1009`의 `extraMessage` = null"은 이 ADR로 대체됨 | (삭제) | 두 ADR의 본문을 이미 고침 |
| `docs/adr/ADR-019-shared-exception-package.md` | `com.tradegene.api_gateway.utils` = `CommonUtil` | `com.tradegene.api_gateway.utils` = `CommonUtil`, `MapperUtil` | `utils` 폴더 |
| `docs/adr/ADR-039-route-source.md` | 메모리 목록도 `adapter/database`에 있음 (`krx_bond_interface`의 `InterfaceTypeReaderImpl`) · `adapter/gateway`에 있고 Spring Cloud Gateway의 인터페이스도 구현함 · 목록을 읽는 쪽이 Spring Cloud Gateway임 | Reader와 Store 구현은 메모리 목록도 `adapter/database`에 있음 (`krx_bond_interface`의 `InterfaceTypeReaderImpl`) · `RouteCacheStoreImpl`과 `RouteReaderImpl`이 `adapter/gateway`에 있음. `RouteCacheStoreImpl`은 Spring Cloud Gateway의 인터페이스도 구현함 · 목 … | `RouteReaderImpl` 21행 |

## 2. 기존 구현 참고 문서 (73곳)

| 문서 | 전 | 후 | 근거 |
|---|---|---|---|
| `docs/ai-context/repository-overview.md` | (open-questions Q10 해결, ADR-009 기각) | (open-questions Q10 해결). 배포를 부탁할 때 기존 MSA와 같은 namespace를 요청함 → `http://<서비스명>:8000` 호출 전제 | ADR-009에서 아직 유효한 내용을 옮김 |
| `docs/ai-context/code-conventions.md` | 목적: 게이트웨이 Java 코드를 기존 tradegene_woori 표준 MSA와 같은 모양으로 쓰기 위한 기준 (C-8) | 목적: 게이트웨이 Java 코드를 기존 서비스와 같은 모양으로 쓰기 위한 기준 (C-8, C-16). 원칙과 승인된 예외 = ADR-018 | 사용자 결정 |
| `docs/ai-context/code-conventions.md` | 기준 모듈: BM, RM, ST. 두 모듈이 다르면 `common`·`rule`을 참고로 봄 | 하나은행과 kdb가 먼저, 그다음 woori에서 참고 기준에 맞는 줄 | 사용자 결정 |
| `docs/ai-context/code-conventions.md` | 1. 만들 클래스와 같은 계층의 기준 모듈 클래스를 1개 이상 고름 | 1. 만들 클래스와 같은 계층에서 참고 기준에 맞는 기존 클래스를 1개 이상 고름 | 사용자 결정 |
| `docs/ai-context/code-conventions.md` | 3. 관례와 다르게 써야 하면(WebFlux·R2DBC·starter 미사용 등) 구현 전에 이유를 보고 | 3. WebFlux 때문에 안 되는 것만 다르게 씀. 다른 이유로 다르게 써야 하면 구현 전에 사용자 승인을 받음 (승인된 예외 = ADR-018 4-3절) | 사용자 결정 |
| `docs/ai-context/code-conventions.md` | record · DTO·model 패키지 금지. 다른 클래스 안의 작은 중첩 값 묶음만 허용 (RM 선례) | record · 쓰지 않음 | record를 쓰는 파일 하나은행 0, kdb 0 |
| `docs/ai-context/code-conventions.md` | 필드 주입 · 금지 (`@Value` 필드 포함). 설정 값은 생성자·`@Bean` 메서드 인자로 받음 | 설정 값 · `@Value` 필드로 받음. 그 밖의 필드 주입(`@Autowired`)은 금지. 비밀 5개는 `Environment`로 읽음 (ADR-018 4-3절) | 필드로 받는 파일 하나은행 12, kdb 7 / 생성자나 인자 0, 2. 두 저장소의 `BondMarketMakingOrderService` 41~42행 |
| `docs/ai-context/code-conventions.md` | 출력 변환 `MapperUtil.copyProperties` (starter) · BM Controller 459 · 미적용: 예외를 삼키고 덜 채운 객체를 돌려줌(ST `utils/MapperUtil.java` 33~38) → 대체값 금지와 충돌. `_set…`에서 setter로 채움 | 입력과 출력 변환 `MapperUtil.copyProperties` (starter). 이름이 다르거나 새로 만드는 칸은 복사한 뒤 setter로 채움 · BM Controller 459. 쓰는 파일: 컨트롤러 하나은행 95/110, 산업은행 129/141. application 95/148, 145/176. domain 119/140, 166/215 · 적용 [A] [소스 검사]: 게이트웨이 `ut …` | 컨트롤러 95/110, 129/141. application 95/148, 145/176. domain 119/140, 166/215 (사용자 결정 1B) |
| `docs/ai-context/code-conventions.md` | 부분 적용: 상속 없이 같은 칸을 직접 둠 | 적용: `base`에 같은 이름의 클래스를 두고 상속함 (P4-2에서 만듦). 상속하는 DTO 하나은행 472개, 산업은행 692개 | 상속하는 DTO 하나은행 472개, kdb 692개 |
| `docs/ai-context/code-conventions.md` | 목록 전체를 바꾸는 `replace`, 비교 `compare`, 상태를 읽는 `isLoaded`가 있음 (ADR-039) | 목록 전체를 바꾸는 `replace`와 상태를 읽는 `isLoaded`가 있음. 설정 파일의 라우트를 읽는 것은 `RouteReader`, 비교는 도메인 서비스 (ADR-039) | 커밋 6 |
| `docs/ai-context/code-conventions.md` | 부분 적용: 위치 그대로, 방식은 `TransactionalOperator` | 적용: `@Transactional`. P4-2에서 테스트로 확인 | 하나은행 123/148, kdb 163/176. ADR-002 53행 |
| `docs/ai-context/code-conventions.md` | 적용 · / · `_check…Input` = 필수 | 적용 [소스 검사]. application service에도 구역 주석을 둠 (하나은행 121/148, 산업은행 162/176) · / · `_check…Input` = 필수 | application 121/148, 162/176. domain 139/140, 214/215 |
| `docs/ai-context/code-conventions.md` | 부분 적용: 게이트웨이 해당 코드 (예 `ERROR_1007`) | 적용: `ERROR_0002`, 400 (ADR-014) | 도메인 서비스 하나은행 67/140, kdb 84/215 (사용자 결정 3B) |
| `docs/ai-context/code-conventions.md` | common, BM, RM, `portfolio`, `bond_order`의 application service 35개 중 34개 (12/25 집계). 예외 1개는 RM `EvaluationMidPriceService` | common, BM, RM, `portfolio`, `bond_order`의 application service 35개 중 34개 (12/25 집계) | 예외로 든 클래스가 참고 기준에 맞지 않음 |
| `docs/ai-context/code-conventions.md` | 설정 값을 받는 도메인 서비스는 생성자를 직접 씀 (근거 3개) | (삭제) | 근거 3개가 모두 참고 기준에 맞지 않음. 게이트웨이도 필드로 고침 (커밋 1) |
| `docs/ai-context/code-conventions.md` | `@Value` 필드 주입 · BM Service 41~42 · 미적용 [A] (1절 결정) | 설정 값 = `@Value` 필드 (`private`, final 아님) · BM Service 41~42. 필드로 받는 파일 하나은행 12, 산업은행 7. 생성자나 인자로 받는 파일 0, 2 · 적용 [A] | 필드로 받는 파일 하나은행 12, kdb 7 / 생성자나 인자 0, 2. 두 저장소의 `BondMarketMakingOrderService` 41~42행 |
| `docs/ai-context/code-conventions.md` | enum 예외 3건 | 예외 없음. 모두 `Code` 상수 | enum 0/27, 0/27 |
| `docs/ai-context/code-conventions.md` | `{}` 적용, 이모지 미적용 | 적용 | 이모지가 있는 로그 하나은행 0개, kdb 2개라 기존 패턴이 아님 |
| `docs/ai-context/code-conventions.md` | 보조 메서드 `private _set…`·`_check…`·`_valid…` · 위 파일들 · 적용 | private 메서드는 `_`로 시작 (`_set…`·`_check…`·`_valid…`) · 위 파일들. `_`로 시작하는 private 메서드 하나은행 3,518 / 아닌 것 102, 산업은행 5,006 / 76 · 적용 [A] | 3,518 / 102, 5,006 / 76 |
| `docs/ai-context/code-conventions.md` | 묶음 순서만 적용 [R]. 게이트웨이는 와일드카드를 쓰지 않음. IntelliJ 기본값으로 보임 (INFERRED) | 적용: 한 패키지에서 5개 이상이면 와일드카드 [소스 검사], 묶음 순서 [R]. IntelliJ 기본값으로 보임 (INFERRED) | 와일드카드 하나은행 501 / 하나씩 14, kdb 703 / 12 |
| `docs/ai-context/code-conventions.md` | 클래스 주석은 인계 목적으로 둠 (한글, 날짜·버전 없음) | 메서드 위의 설명은 `/** */`로(private 메서드도 같음), 필드와 메서드 안의 설명은 `//`로 씀 [소스 검사]. 클래스와 메서드 설명의 Javadoc은 인계 목적의 승인된 예외임 (한글, 날짜·버전 없음, ADR-018 4-3절) | 클래스와 메서드의 설명 주석은 승인된 예외 (ADR-018 4-3절) |
| `docs/ai-context/code-conventions.md` | (없음) | `instanceof` 변수 선언과 화살표 `switch`를 쓰지 않음. 기동할 때 하는 일은 `ApplicationReadyEvent` | 커밋 5, 7 |
| `docs/ai-context/code-conventions.md` | 게이트웨이 · 한글 메서드 이름 + 한글 `@DisplayName`, `@SpringBootTest(RANDOM_PORT)` (1절 결정) | 게이트웨이 · 한글 메서드 이름 + 한글 `@DisplayName`, `@SpringBootTest(RANDOM_PORT)`. 기존에 공통 관례가 없어 게이트웨이가 정함 (1절 결정) | `@DisplayName`이 있는 테스트 하나은행 0, kdb 0 |
| `docs/ai-context/code-conventions.md` | 4절에 규칙 목록 1차, 2차 | 목록은 ADR-018 4-5절에만 두고 링크 | 같은 내용을 두 문서에 두지 않음 |
| `docs/ai-context/patterns.md` | PAT-008 · 컨트롤러 인자·결과 AOP 로그 · 미적용 · monitoring.md 2절 | PAT-008 · 컨트롤러 인자·결과 AOP 로그 · 승인된 예외 · monitoring.md 2절 | 공통 라이브러리라 기존은 모든 컨트롤러에 적용됨 (사용자 결정 2A) |
| `docs/ai-context/patterns.md` | PAT-014 · 트랜잭션 위치 · 부분 적용 · api-conventions.md 4절 | PAT-014 · 트랜잭션 위치 · 적용 · api-conventions.md 4절 | 하나은행 123/148, kdb 163/176 |
| `docs/ai-context/patterns.md` | PAT-028 · actuator `restart` 노출 · 미적용 · monitoring.md 3절 | PAT-028 · actuator `restart` 노출 · 적용 (노출은 `prometheus,health`만) · monitoring.md 3절 | 노출 설정 하나은행 58개, kdb 50개가 모두 `prometheus,health` |
| `docs/ai-context/patterns.md` | PAT-035 · 서비스 클래스 모양 · 부분 적용 · code-conventions.md 3.4 | PAT-035 · 서비스 클래스 모양 · 적용 · code-conventions.md 3.4 | `@Value` 필드와 `@Transactional`이 기존과 같아짐 |
| `docs/ai-context/patterns.md` | PAT-036 · 업무 정합성 검증 `_valid…` · 부분 적용 · code-conventions.md 3.4 | PAT-036 · 업무 정합성 검증 `_valid…` · 적용 · code-conventions.md 3.4 | 사용자 결정 3B |
| `docs/ai-context/patterns.md` | PAT-045 · starter 유틸 의존 (`MapperUtil`·`@QueryString` 등) · 미적용 · code-conventions.md 3.1 | PAT-045 · starter 유틸 의존 (`MapperUtil`·`@QueryString` 등) · 부분 적용 · code-conventions.md 3.1 | 사용자 결정 1B |
| `docs/ai-context/patterns.md` | PAT-027 · helm env·DB 접속 전달 · 부분 적용 · repository-overview.md 5절 | PAT-027 · helm env·DB 접속 전달 · 적용 · repository-overview.md 5절 | 서명 키를 기존처럼 프로필 설정 파일에 둠 (ADR-029) |
| `docs/ai-context/patterns.md` | `1007` 중복 등록 409 | 업무 규칙 위반은 `0002`, 400 | 사용자 결정 3B |
| `docs/ai-context/patterns.md` | 적용: 미적용 / 이유: 게이트웨이는 본문·토큰을 기록하지 않음 | 적용: 승인된 예외 (ADR-018 4-3절). 두지 않음 / 이유: 비밀번호와 토큰이 든 요청과 응답 본문을 기록하지 않음 | 사용자 결정 2A |
| `docs/ai-context/patterns.md` | 적용: 부분 적용. 위치(application service)는 그대로, 방식은 reactive 트랜잭션 `TransactionalOperator` (ADR-002 채택 R2DBC 2026-12-14, Q8 해결). | 적용: 적용. application service 메서드에 `@Transactional` (하나은행 123/148, 산업은행 163/176). `Mono`를 돌려주는 메서드에서도 되는지는 P4-2에서 테스트로 확인 (ADR-002). | 하나은행 123/148, kdb 163/176 |
| `docs/ai-context/patterns.md` | TTL은 bond_algorithm 업무 시계·MIM 지표 키에서 확인 | TTL은 `redisTemplate.expire(key, …)`로 정함 (산업은행 `data_management`의 `KrxMarketExecutionCandleCacheStoreImpl` 23, 29행) | 근거로 든 코드가 참고 기준에 맞지 않음. kdb의 줄로 바꿈 |
| `docs/ai-context/patterns.md` | 적용: 부분 적용. 같은 env 이름 사용, 서명 키는 Secret으로 받는 방식을 새로 요청 [제안] (Q21) | 적용: 적용. 같은 env 이름을 쓰고, 서명 키는 기존처럼 프로필 설정 파일에 둠 (ADR-029) | ADR-029 |
| `docs/ai-context/patterns.md` | 적용: 미적용. 게이트웨이는 `prometheus,health`만 노출 [제안] | 적용: 매칭엔진만의 설정이라 따르지 않고, 기존 서비스와 같게 `prometheus,health`만 노출함 (설정 파일 하나은행 58개, 산업은행 50개가 모두 같음) | 하나은행 58개, kdb 50개 |
| `docs/ai-context/patterns.md` | 사용 범위: 표준 MSA. record는 RM의 포트·서비스 안 중첩 값 묶음 4건뿐 | 사용 범위: 표준 MSA. record를 쓰는 파일은 하나은행 0개, 산업은행 0개 → 게이트웨이도 쓰지 않음 | 0개, 0개 |
| `docs/ai-context/patterns.md` | 적용: 부분 적용. 반환 `Mono<…>`, `@QueryString`·`MapperUtil` 미적용 (PAT-045) | 적용: 부분 적용. 반환 `Mono<…>`. DTO 복사는 `MapperUtil` (PAT-045). `@QueryString`은 MVC 전용이라 P4-2에서 정함 | 사용자 결정 1B |
| `docs/ai-context/patterns.md` | 적용: 부분 적용. 빈 애노테이션 = application `@Service`·domain `@Component` (12/16 사용자 결정), 트랜잭션 = `TransactionalOperator` (PAT-014), `@Value` 필드 주입 금지 | 적용: 적용. 빈 애노테이션 = application `@Service`·domain `@Component` (12/16 사용자 결정), 트랜잭션 = `@Transactional` (PAT-014), 설정 값 = `@Value` 필드 | 필드로 받는 파일 하나은행 12, kdb 7 / 생성자나 인자 0, 2. 두 저장소의 `BondMarketMakingOrderService` 41~42행 |
| `docs/ai-context/patterns.md` | 적용: 부분 적용. 게이트웨이 해당 코드(예 `ERROR_1007`), reactive 연산자 안에서 던짐 [제안] | 적용: 적용. `ERROR_0002`, 400 (ADR-014). reactive 연산자 안에서 던짐 | 하나은행 67/140, kdb 84/215 |
| `docs/ai-context/patterns.md` | 적용: 적용 (reviewer). 클래스 주석은 인계 목적으로 둠 | 적용: 적용 (소스 검사와 reviewer). 5개 이상이면 와일드카드. Javadoc은 인계 목적의 클래스와 메서드 설명에만 쓰고, 필드와 메서드 안의 설명은 `//`로 씀 (ADR-018) | 와일드카드 하나은행 501 / 14, kdb 703 / 12 |
| `docs/ai-context/patterns.md` | 적용: 미적용. 변환은 `_set…`에서 setter로, GET 질의 DTO 바인딩은 P4-2에서 정함 (open-questions Q25) / 이유: starter 미사용(ADR-004), 대체값 금지와 충돌 | 적용: 부분 적용. `MapperUtil.copyProperties`는 게이트웨이 `utils`에 같은 코드로 두고 씀. 복사 오류를 넘기는 것은 대체값 금지의 예외 (ADR-018 4-3절). GET 질의 DTO 바인딩은 P4-2에서 정함 (open-questions Q25) / 이유: `@QueryString`과 `WorkContextUtil`은 MVC와 스레드 기준이라 WebFlux에서 쓸 수 없음 | 사용자 결정 1B |
| `docs/ai-context/redis.md` | TTL 근거: `bond_algorithm`의 업무 시계, `market_indicator_management`의 설정 | 산업은행 저장소 `KrxMarketExecutionCandleCacheStoreImpl` 23, 29행 | 앞의 두 근거는 참고 기준에 맞지 않음 |
| `docs/ai-context/redis.md` | 기준 모듈 2개에는 읽기만 있음. 저장은 common, data_management, rule, market_indicator_management, bond_algorithm에서 찾음. | BM과 RM에는 읽기만 있음. 저장은 common, data_management, rule에서 찾음. | 뺀 두 모듈의 저장 코드는 참고 기준에 맞지 않음 |
| `docs/ai-context/monitoring.md` | 직접 만드는 지표의 이름 · REUSE · 모듈 이름으로 시작함 (`market_indicator_management`의 `KrxIndicatorLiveEngineRuntime.java` 72, `application.properties` 29). 게이트웨이 = | 직접 만드는 지표의 이름 · 기존 패턴 없음 · 게이트웨이가 정함: 모듈 이름으로 시작함 = | 하나은행과 kdb에 직접 만든 지표 0개. 든 근거는 참고 기준에 맞지 않음 |
| `docs/ai-context/monitoring.md` | `probes.enabled`가 없음 (INFERRED: | `probes.enabled`가 없음. 하나은행과 산업은행에도 0개 → 게이트웨이의 `probes.enabled=true`는 게이트웨이가 정한 것 (쿠버네티스 밖에서도 경로를 열기 위함) (INFERRED: | 하나은행과 kdb에 0개 |
| `docs/ai-context/monitoring.md` | 인자·결과 전체 로그 · AVOID · 게이트웨이는 본문·토큰 기록 금지 | 인자·결과 전체 로그 · 승인된 예외 · 비밀번호와 토큰이 든 본문을 기록하지 않음 (ADR-018 4-3절) | 사용자 결정 2A |
| `docs/ai-context/monitoring.md` | 매칭엔진의 `restart` 엔드포인트 무제한 노출 · AVOID · 게이트웨이는 `prometheus,health`만 노출 [제안] | 노출하는 엔드포인트 · REUSE · 기존과 같게 `prometheus,health`만 (하나은행 58개, 산업은행 50개가 모두 같음). `restart`를 여는 것은 매칭엔진뿐임 | 하나은행 58개, kdb 50개 |
| `docs/ai-context/http-trace.md` | 게이트웨이 전용 `1001`~`1009`. 범용 오류는 `0001`·`0003`·`9999` 값 재사용 | 게이트웨이 전용 `1001`~`1006`·`1008`·`1009`. 범용 오류와 업무 규칙 위반은 `0001`·`0002`·`0003`·`9999` 값 재사용 | 사용자 결정 3B |
| `docs/ai-context/http-trace.md` | 게이트웨이 `9999`는 예외 문구를 내보내지 않음 (ADR-014) → 12/16 starter와 같게 예외 원문 (결정됨, ADR-020) | starter와 같게 예외 원문 (결정됨, ADR-020) | 옛 문장 삭제 |
| `docs/ai-context/http-trace.md` | (매칭엔진 선례, admin-ui.md) | (하나은행 저장소 `eugene_derivative_interface`의 `application-kprod.properties` 26행) | 매칭엔진은 참고 대상이 아님 |
| `docs/ai-context/admin-ui.md` | 매칭엔진 `src/main/resources/application.properties` 7행 `server.forward-headers-strategy=framework` (소스 | `server.forward-headers-strategy=framework`: 하나은행 저장소 `eugene_derivative_interface`의 `application-kprod.properties` 26행. 매칭엔진 `src/main/resources/application.properties` 7행도 같음 (소스 | 매칭엔진만 근거로 들고 있었음 |
| `docs/ai-context/api-conventions.md` | `@Transactional` 위치 · ADAPT · R2DBC면 reactive 트랜잭션 | `@Transactional` 위치와 방식 · REUSE · application service 메서드에 붙임. `Mono`를 돌려주는 메서드에서 되는지 P4-2에서 확인 (PAT-014) | 하나은행 123/148, kdb 163/176 |
| `docs/ai-context/api-conventions.md` | (없음) | 화면이 받는 페이징 형식 `KeysetInfo` | 첫 분석 문서에만 있던 사실을 옮김 |
| `docs/ai-context/repository-overview.md` | (없음) | 로그 볼륨 `/logs`는 `emptyDir` | 첫 분석 문서에만 있던 사실을 옮김 |
| `docs/ai-context/README.md` | 기준 문서는 이 폴더. `../proposals/api_gateway_existing_patterns.md`는 첫 분석 기록으로만 남김 (대체됨, 갱신하지 않음) | 기준 문서는 이 폴더 | 첫 분석 문서를 지움 |
| `docs/ai-context/README.md` | 기존 패턴이 게이트웨이 구조(WebFlux, starter 미사용, 독립 애플리케이션)와 맞지 않으면 그대로 복사하지 않음 / 필요한 패턴이 없거나 맞지 않으면 구현 전에 보고 | 기존 패턴을 그대로 따르고, WebFlux 때문에 안 되는 것만 다르게 씀. 다른 이유의 예외는 구현 전에 사용자 승인을 받음 (ADR-018) / 필요한 패턴이 없으면 구현 전에 보고 / 작성 방식의 참고 기준 = 하나은행과 산업은행 저장소가 먼저, 그다음이 `tradegene_woori`에서 참고 기준에 맞는 줄. 근거는 `.claude/scripts/check-references.py`로 확인 | 사용자 결정 |
| `docs/ai-context/http-trace.md` | WebMvcAutoConfiguration.java` 15~45` | WebMvcAutoConfiguration.java` 15~44` | 스크립트가 찾은 낡은 줄 번호 |
| `docs/ai-context/http-trace.md` | `WebAutoConfiguration`(13~45) | `WebAutoConfiguration`(13~41) | 스크립트가 찾은 낡은 줄 번호 |
| `docs/ai-context/http-trace.md` | `ExceptionAutoConfiguration`(8~16) | `ExceptionAutoConfiguration`(8~15) | 스크립트가 찾은 낡은 줄 번호 |
| `docs/ai-context/monitoring.md` | 매칭엔진의 지표 설정 10~14행 | 참고 대상이 아니라는 한 줄 | 참고 기준에 맞지 않는 코드라 근거에서 뺌 |
| `docs/ai-context/open-questions.md` | `management.*` 설정 위치 → `application.properties` 10~14 | `management.*` 설정 위치 → 기본 설정 파일. 참고 대상이 아님 | 참고 기준에 맞지 않는 코드라 근거에서 뺌 |
| `docs/ai-context/patterns.md` | 근거: 매칭엔진 설정 11~14행 | (삭제) | 참고 기준에 맞지 않는 코드라 근거에서 뺌 |
| `docs/ai-context/patterns.md` | `algorithm_matching_engine/…/adapter/web/MyPageRouter.java` 23~, `application.properties` 7 (VERIFIED-SRC) | `algorithm_matching_engine/…/adapter/web/MyPageRouter.java` 23~, 하나은행 저장소 `eugene_derivative_interface`의 `application-kprod.properties` 26 (VERIFIED-SRC) | 하나은행의 같은 설정 줄로 바꿈 |
| `docs/ai-context/patterns.md` | 근거: `algorithm_matching_engine/src/main/resources/application.properties` 10·12 (VERIFIED-SRC, 12행은 12/15 추가) | 근거: `algorithm_matching_engine`의 기본 설정 파일 (VERIFIED-SRC). 사실만 적은 것이고 참고 대상이 아님 | 참고 기준에 맞지 않는 코드라 근거에서 뺌 |
| `docs/ai-context/persistence.md` | `JdbcTemplate` 사용 0 (`bond_algorithm` `NativeSql.java` 주석에만 "종전 JdbcTemplate"으로 나옴 — JPA 전환 완료) | `JdbcTemplate` 사용 0 | 참고 기준에 맞지 않는 코드라 근거에서 뺌 |
| `docs/ai-context/admin-ui.md` | 배치 컨트롤러 13~180행 | 참고 대상이 아니라고 적음 | 참고 기준에 맞지 않는 코드라 근거에서 뺌 |
| `docs/ai-context/code-conventions.md` | 적용 [R], 로그를 남기는 클래스에만 붙임. | 적용 [R]. 도메인과 application service에는 로그를 쓰지 않아도 붙임 (도메인 하나은행 99/135, 산업은행 178/212. application 111/144, 132/176). | 도메인 99/135, 178/212. application 111/144, 132/176 |
| `docs/ai-context/code-conventions.md` | `CommonUtil.isNullOrBlank` (5개 서비스에서 277번) | `CommonUtil.isNullOrBlank` (5개 서비스에서 277번), ID는 `isNullOrZero` | 하나은행 `BondMarketMakingOrderDomainService` 389, 403행 |
| `docs/ai-context/code-conventions.md` | (없음) | 주입 필드 사이에 빈 줄을 두지 않음 | 132/135, 183/188 |
| `docs/ai-context/code-conventions.md` | (도메인 하나은행 99/135, 산업은행 178/212. application 111/144, 132/176) | (도메인 하나은행 103/140, 산업은행 178/212. application 115/148, 132/176) | 같은 범위로 다시 셈 |
| `docs/ai-context/code-conventions.md` | 주입 필드 사이에 빈 줄을 두지 않음 · 서비스 하나은행 132/135, 산업은행 183/188 · 적용 [R] | 주입 필드마다 빈 줄을 두지 않음 · 모든 필드 사이에 빈 줄을 둔 서비스 하나은행 3/192, 산업은행 5/254 · 적용 [R] | 같은 범위로 다시 셈 |

## 3. 인계 문서와 학습 문서 (23곳)

| 문서 | 전 | 후 | 근거 |
|---|---|---|---|
| `ADR, ai-context, guide, 용어집의 링크` | ADR-007, 009, 021, 023, 026 | ADR-032, 029, 033, 038로 바꾸거나 지움 (위 표에 없는 번호만 바뀐 줄) | ADR 5개 삭제 |
| `guide/api.md` | 어느 서비스에서나 같은 뜻인 범용 오류(필수 입력 누락, 입력값 오류, 시스템 오류)는 기존 MSA의 공통 코드(`0001`·`0003`·`9999`)와 | 어느 서비스에서나 같은 뜻인 범용 오류(필수 입력 누락, 업무 규칙 위반, 입력값 오류, 시스템 오류)는 기존 MSA의 공통 코드(`0001`·`0002`·`0003`·`9999`)와 | 사용자 결정 3B (ADR-014) |
| `guide/api.md` | `1007`, 409, 중복 등록 | (삭제) | 사용자 결정 3B (ADR-014) |
| `guide/api.md` | (없음) | `0002`, 400, 업무 규칙 위반 행 | 사용자 결정 3B (ADR-014) |
| `guide/architecture.md` | 범용 오류는 starter 값 재사용(`0001`·`0003`·`9999`) | 범용 오류와 업무 규칙 위반은 starter 값 재사용(`0001`·`0002`·`0003`·`9999`) | ADR-014 |
| `guide/architecture.md` | (이름 접미사·DTO에 record 금지·필드 주입 금지 등) | (이름 접미사, record 금지, 설정 값은 `@Value` 필드 등) | ADR-018 |
| `guide/architecture.md` | 기존 MSA와 같음 | 기존 서비스와 같고, WebFlux 때문에 안 되는 것과 승인된 8가지만 다름 | ADR-018 |
| `guide/architecture.md` | record는 DTO·model에 쓰지 않음. 일부는 ArchUnit 테스트로 강제 | record와 코드값 enum은 쓰지 않고, DTO 복사는 `MapperUtil`로 함. 일부는 ArchUnit과 소스 검사 테스트로 강제 | ADR-018 |
| `guide/authentication.md` | 자격 증명 출처 · `domain/code/TokenSourceCode` · / · 인증 실패 사유 · `domain/code/AuthenticationFailureCode` | 자격 증명 출처 · `domain/code/Code`의 `TOKEN_SOURCE_…` · / · 인증 실패 사유 · `domain/code/Code`의 `AUTHENTICATION_FAILURE_…` | 커밋 3 |
| `README.md` | (DTO·model record 금지, 필드 주입 금지, 서비스·어댑터 필드 final, | (record 금지, 설정 값은 `@Value` 필드, 서비스·어댑터의 그 밖의 필드는 final, private 메서드는 `_`로 시작, | ADR-018 |
| `README.md` | (없음) | 새 테스트 6개의 설명 | 새 테스트 |
| `docs/learning/jwt.md` | `JwtParser` 빈 3개는 명시 생성자 + `@Qualifier` | `JwtParser` 빈 3개는 필드 이름과 같은 빈으로 주입됨 (`@RequiredArgsConstructor`) | 커밋 2 |
| `docs/learning/jwt.md` | `domain/code/TokenSourceCode`: 출처 COMMON·AUTH·GATEWAY·SESSION·BEARER | `domain/code/Code`의 `TOKEN_SOURCE_…`: 출처 COMMON·AUTH·GATEWAY·SESSION·BEARER. 모르는 값은 마지막에 1001로 거절함 | 커밋 3 |
| `docs/learning/archunit.md` | (규칙 37개: 패키지 의존 9개 + 작성 관례 9개 + 공통 예외·응답 클래스 3개 + 기존 서비스의 클래스 모양 16개, 그리고 `Code.java`를 읽는 소스 검사 1개) | (규칙 43개), 컴파일하면 남지 않는 것을 소스에서 보는 `SourceRules.java` (8가지) | 규칙 수를 다시 셈 |
| `docs/learning/archunit.md` | `dtoAndModelClassesMustNotBeRecords`·`noFieldInjection` | `recordsMustNotBeUsed`·`noFieldInjection`·`valuesMustBeInjectedIntoFields` | 커밋 1, 4 |
| `docs/learning/archunit.md` | (스프링 `@Autowired`·`@Value`, `@Inject`·`@Resource`)을 기준 패키지 범위 규칙에 붙여 씀 | (스프링 `@Autowired`·`@Value`, `@Inject`·`@Resource`)을 기준 패키지 범위 규칙에 붙여 씀. 설정 값은 기존 서비스처럼 필드로 받으므로 `@Value`는 뺌 | 커밋 1 |
| `docs/glossary.md` | 409 Conflict = 관리 API 중복 등록 거절 | (삭제) | 쓰는 곳이 없어짐 (ADR-014) |
| `docs/glossary.md` | Reactive Transaction (`TransactionalOperator`) | Reactive Transaction (`@Transactional`) | 하나은행 123/148, kdb 163/176 |
| `guide/configuration.md` | 로그에는 설정 이름만 남고 값은 남지 않습니다. | 로그에는 설정 이름만 남습니다. 다만 `DB_URL`이나 `DB_USER` 값 안에 풀리지 않는 `${…}`가 있으면 Spring의 오류 문구에 그 값이 나올 수 있습니다. 비밀번호는 나오지 않습니다. | `DatabaseConfig` 45~49행 |
| `guide/configuration.md` | 오류 문구에는 설정 키 이름만 나오고 값·길이는 나오지 않습니다 | 오류 문구에는 설정 키 이름만 나오고 서명 키의 값·길이는 나오지 않습니다 (issuer 값 안에 풀리지 않는 `${…}`가 있으면 issuer는 나올 수 있음) | `JwtConfig` 70행 |
| `README.md` | 모양이 틀리면 기동 실패, 오류 문구에 값 없음 | 모양이 틀리면 기동 실패, 오류 문구에 비밀번호 없음 | `DatabaseConfigTest` 164~175행 |
| `docs/learning/jwt.md` | 사번 없는 신원 거절(`_validIdentity`, P3-3 전 임시), 헤더 교체(`_setForwardExchange`·`_removeCredentialCookies`) | 사용자 ID나 로그인 아이디가 없는 신원 거절(`_validIdentity`), 헤더 교체(`_setForwardExchange`·`_setForwardCookie`) | `JwtAuthenticationFilter` |
| `guide/architecture.md` | `utils`(`CommonUtil`) | `utils`(`CommonUtil`, `MapperUtil`) | `utils` 폴더 |

## 4. 지침 (17곳)

| 문서 | 전 | 후 | 근거 |
|---|---|---|---|
| `CLAUDE.md 맨 앞` | (없음) | 이 문서의 규칙도 고칠 수 있음. 부딪히면 사용자에게 묻고 문서를 고침. 비밀 값, 커밋과 배포 권한, 다른 모듈과 DB는 예외 | 승인된 문구 |
| `CLAUDE.md` | 대체가 필요해 보이면 구현 전에 사용자에게 물음 | 대체가 필요해 보이면 구현 전에 사용자에게 물음. 예외: `MapperUtil.copyProperties`는 기존 서비스처럼 복사 오류를 로그만 남기고 넘김. 받은 쪽이 필수 값을 검사함 (ADR-018) | 승인된 문구 |
| `CLAUDE.md` | `docs/proposals/api_gateway_existing_patterns.md`는 대체됨 (첫 분석 기록, 갱신 안 함) → 참고하지 말고 ai-context를 씀. 근거 순위 = 소스 > ai-context | 근거 순위 = 소스 > ai-context | 첫 분석 문서를 지움 |
| `CLAUDE.md` | 기존 구현 참고 모듈: `bond_market_making_order`·`risk_management` (2026-12-14 사용자 결정) | [중요] 기존 패턴을 그대로 따름. WebFlux 때문에 안 되는 것만 예외로 둠 (2026-12-25 사용자 결정, ADR-018) / 작성 방식(클래스 모양, 이름, 주석)의 기준: `/mnt/c/project_if/tradegene`(하나은행)과 `/mnt/c/project_if/tradegene_kdb`가 먼저이고, 그다음이 `tradegene_woori`에서 참고 기준에 맞는 줄 / 지금 동 … | 승인된 문구 |
| `CLAUDE.md` | 결정이 바뀌면 새 ADR을 쓰고 이전 ADR 상태를 "대체됨 (ADR-xxx)"으로 바꿈 (이전 내용은 지우지 않음) | 같은 주제의 결정이 바뀌면 그 ADR을 고치고, 새 ADR은 주제가 새로울 때만 씀. 필요 없어진 ADR은 사용자 확인 뒤 지움 (이전 내용은 Git 이력, 규칙 = `docs/adr/README.md`) | 사용자 결정 (ADR 규칙 변경) |
| `CLAUDE.md` | 생성자 주입 → 계층별 | 생성자 주입 (`@RequiredArgsConstructor`), 설정 값은 `@Value` 필드 → 계층별 | 승인된 문구 |
| `CLAUDE.md` | 범용 오류(필수 누락·입력값 오류·시스템 오류) | 범용 오류(필수 누락·업무 규칙 위반·입력값 오류·시스템 오류) | 승인된 문구 |
| `CLAUDE.md` | `docs/proposals/`는 첫 제안·분석 기록 | `docs/proposals/`는 첫 제안 기록과 DDL 초안 | 첫 분석 문서를 지움 |
| `CLAUDE.md` | (대체됨) 첫 패턴 분석 기록 · `docs/proposals/api_gateway_existing_patterns.md` | (삭제) | 첫 분석 문서를 지움 |
| `.claude/agents/architect.md` | (없음) | 기존 패턴의 기준과 예외는 `CLAUDE.md` 5절을 따른다. | 승인된 문구 |
| `.claude/agents/architect.md` | 같은 계층의 기준 모듈 클래스를 "따라 쓸 | 같은 계층에서 `CLAUDE.md` 5절 기준에 맞는 기존 클래스를 "따라 쓸 | 승인된 문구 |
| `.claude/agents/developer.md` | (없음) | 기존 패턴의 기준과 예외는 `CLAUDE.md` 5절을 따른다. | 승인된 문구 |
| `.claude/agents/reviewer.md` | (없음) | 기존 패턴의 기준과 예외는 `CLAUDE.md` 5절을 따른다. WebFlux가 아닌 이유의 예외가 사용자 승인 없이 있으면 `REQUEST CHANGES` | 승인된 문구 |
| `AGENTS.md` | (없음) | 기존 패턴의 기준과 예외는 `CLAUDE.md` 5절을 따름 | 승인된 문구 |
| `.claude/skills/gateway-feature/SKILL.md` | (새 파일마다 기준 모듈 파일:줄, | (새 파일마다 `CLAUDE.md` 5절 기준에 맞는 기존 클래스 파일:줄, | 승인된 문구 |
| `docs/proposals/api_gateway_existing_patterns.md` | 첫 분석 문서 (179줄) | (삭제) | ai-context와 대조해 빠진 2가지(`KeysetInfo`, `/logs` 볼륨)를 옮긴 뒤 지움. 나머지는 모두 있음 |
| `CLAUDE.md` | `com.tradegene.api_gateway.utils` = `CommonUtil` | `com.tradegene.api_gateway.utils` = `CommonUtil`, `MapperUtil` | `utils` 폴더 (사용자 확인) |
