# api_gateway — 개발 Agent 지침

tradeGene 화면·외부 호출과 기존 MSA 사이에 서는 API Gateway 모듈 (Spring Cloud Gateway Server WebFlux). 기존 MSA 코드를 바꾸지 않고 인증·신원 전파·API별 권한·사용량 제한·장애 격리·요청 추적을 한 입구에서 처리함.

- 이 문서의 규칙도 고칠 수 있음. 기존 패턴이나 사용자의 새 결정과 부딪히면 이 문서를 근거로 밀어붙이지 않고, 어느 규칙이 왜 부딪히는지 사용자에게 물은 뒤 문서를 고침
- 예외: 비밀 값 기록 금지, 커밋과 배포 권한, 다른 모듈과 DB를 바꾸지 않는 것은 사용자가 바꾸기 전까지 늘 지킴
- [중요] 상위 폴더의 알고리즘 개발용 문서(`../CLAUDE.md`·그 안에서 가져오는 `bond_algorithm/CLAUDE.md`·다른 모듈 `CLAUDE.md`, 작업 공간 `../../CLAUDE.md`)는 읽지 않음 (2026-12-14 사용자 결정: 이 모듈과 무관). `.claude/settings.local.json`의 `claudeMdExcludes`가 자동 적재를 끄고 `Read` deny가 직접 열람을 막음. 이 모듈에 필요한 공통 규칙은 2절 "공통 규칙"에 옮겨 둠 → 규칙의 기준은 이 문서
- 알고리즘 개발용 멀티 에이전트 체계(리뷰어 세션·handoff·자동 순환)와 연결하지 않음 (2026-12-11 사용자 결정). 모듈 문서 승인·커밋 판단은 사용자가 직접 함
- 이 모듈 전용 하위 agent 3개 = `.claude/agents/` architect·developer·reviewer (2026-12-11 사용자 결정). 쓰는 방식은 6절
- 기존 시스템과의 약속 요약 = 4절, 기존 구현 참고 문서 = `docs/ai-context/` (4절 끝 목록)

## 1. 개요

| 항목 | 값 |
|---|---|
| 폴더 · `rootProject.name` | `api_gateway` |
| 배포·서비스·애플리케이션 이름 | `api-gateway` (Jenkinsfile이 폴더 이름의 `_`를 `-`로 바꿈) |
| 경로 | `/app/api-gateway` (HTTPRoute가 앞부분 제거 + `X-Forwarded-Prefix`) |
| 패키지 | `com.tradegene.api_gateway` |
| 버전 | Java 17 · Spring Boot 3.5.16 · Spring Cloud 2025.0.3 |
| 포트 | dev 8000 (로컬도 8000, `application.properties`) |
| 저장 | PostgreSQL (API 목록·권한·정책), Redis (정책 변경 신호·사용량 제한) |
| 관측 | Prometheus (파드 어노테이션), Loki (표준 출력), Grafana |
| 화면 | Thymeleaf 내장 관리 화면 (2027-01-08까지), 관리 API(JSON)를 먼저 만듦 |
| 기간 | 2026-12-11 ~ 2027-01-08, 회사 개발 서버 한정 |

- 흐름: 요청 → trace_id 부여 → JWT 검증 → 신원 헤더 교체 → API 권한·정책 확인 → 하위 서비스 전달 → 접근 로그 1줄
- 앞단(ingress)은 고객사마다 다름 (Envoy·Kong) → 앞단 제품 기능에 기대지 않음
- Kafka는 쓰지 않음 (접근 로그 = 표준 출력 → Loki, 인스턴스 동기화 = Redis)

## 2. [중요] 범위와 제약

- 범위
  - 발급처 2곳 JWT 검증, 신원 헤더 교체
  - API 목록·역할별 API 권한·정책 관리 (관리 API → 관리 화면)
  - 승인된 범위 안의 사용량 제한·타임아웃·서킷 브레이커
  - trace_id 부여·전파, 접근 로그·지표
  - 개발 서버 배포·검증, 적용·운영 가이드
- 하지 않는 일 (예외는 구현 전 사용자 승인)
  - 기존 MSA 소스, `tradegene-starter`, `tradegene-web` 수정
  - 기존 Kafka 토픽·consumer 변경
  - `k8s`·helm 값 수정 (템플릿 작성·첫 설치·Jenkins 잡 = 인프라, 이 모듈은 요청 내용만 정리)
  - 운영 트래픽을 게이트웨이로 보내는 것
  - 공용 업무 서비스 대상 부하 테스트 (부하 테스트는 목 서버만)
  - 기존 경로를 없애는 것 → 기존 경로가 그대로 되돌림 경로
  - 배포 명령(kubectl 상태 변경·helm 설치/변경·Jenkins 빌드)은 `.claude/settings.json`의 PreToolUse Hook이 차단(deny)하고, `git commit`·`git push`·`svn commit`은 확인창(ask)을 띄움 → 규칙의 원천은 이 절과 10-2절, Hook은 강제 장치
  - 쓰지 않기로 한 말은 `.claude/hooks/check-terms.py`가 노션 쓰기, 파일 쓰기, 커밋 메시지에서 막음. 목록 = `blocked-terms.json`, 사용자가 용어를 지적하면 그 자리에서 `python3 -I .claude/hooks/check-terms.py --add "말" "바꿀 말"`로 추가함
- 공통 규칙 (상위 `tradegene_woori/CLAUDE.md` 1·2·6절 중 이 모듈에 적용되는 것, 2026-12-14 옮김)
  - 커밋 = 회사 개발 서버 자동 배포 (Jenkins 잡 생성 뒤). 모듈 폴더 안 문서 커밋도 재배포 → 9·10절
  - DDL·DML은 사용자가 만들고 실행. AI는 참고 초안만 쓰고, 개발·운영 DB에 DDL·DML을 실행하지 않음 (쓰기 계정 안 씀)
  - 접속은 회사 개발 서버만. 개발 서버 API·개발 DB 조회 계정 조회는 건마다 승인 없이 하되 무엇을 조회·호출했는지 보고에 적음. 상태를 바꾸는 호출은 하기 전에 한 줄 알림. 은행 개발·운영 환경과 운영 DB·브로커·Redis에는 접속하지 않음
  - 대체값 금지: 값이 없거나 읽지 못하면 기본값·대체값·다른 원천 값으로 대신하지 않고 사유와 함께 거부. 대체가 필요해 보이면 구현 전에 사용자에게 물음. 예외: `MapperUtil.copyProperties`는 기존 서비스처럼 복사 오류를 로그만 남기고 넘김. 받은 쪽이 필수 값을 검사함 (ADR-018)
  - 미결 사항·확인 필요 항목을 임의로 확정하지 않음
  - `exture`·`k8s`는 읽기만. 다른 작업의 미커밋 변경에는 손대지 않음
- Superpowers 사용 범위 (2026-12-15 결정): Claude Code에서만 사용하고 Codex에는 추가 설치하지 않음. 사용자 지시와 이 모듈 규칙(범위·승인·보안·작업 위치·커밋 제한)이 Superpowers 일반 워크플로보다 우선함. 충돌하면 해당 흐름을 멈추고 사용자에게 확인함.

## 3. [중요] 인증·신원 규칙

- 개발 서버 발급처 (확인됨(소스) + 보고됨(12/11 사용자 PowerShell 토큰 확인), ai-context PAT-019·020)
  - common: HS512, 클레임 `sub`(로그인 아이디)·`userId`·`roles`·`iat`·`exp`
  - auth: HS256, 클레임 `sub`(= common `userId`)·`iss`·`iat`·`exp` → 로그인 아이디·역할 없음
  - 헤더 `kid`가 같아 kid로 발급처를 구분할 수 없음
  - 서명 키가 개발 서버에서 같다는 것은 관찰 결과일 뿐 → 운영 키·클레임이 같다고 가정하지 않음 (발급처별 키 설정을 분리해 둠)
- 검증: 서명, `exp`, 발급처 판별 규칙(쿠키 이름·클레임), 예상 클레임 구조
- 자격 증명 출처: Authorization Bearer 우선, Bearer 없이 common·auth 쿠키가 함께 오면 거절 (ADR-011)
  - `Authorization` 헤더가 있는데 Bearer 형식이 아니거나 비었으면 쿠키로 내려가지 않고 거절 (ADR-011 보완)
  - Bearer가 없으면 웹 세션 쿠키를 먼저 봄. 세션 쿠키가 있으면 common·auth 쿠키는 보지 않고, 세션이 틀리면 거절 (ADR-035)
- common 토큰은 HS512만 허용: 토큰 헤더의 `alg`를 믿지 않음 (`none`·HS256 등 거절, 개발 서버는 두 발급처 키가 같아 auth 토큰 오인 방지)
- auth 토큰의 로그인 아이디·역할 = common-query `/api/user/detail-all` 조회 + 짧은 TTL 캐시 (비동기·타임아웃)
- 실패하면 거절 (fail closed): 검증 실패·조회 실패·조회 시간 초과에 통과시키지 않음, 대체값 금지 (2절 공통 규칙)
- 신원 헤더 교체
  - 들어온 `user_id`·`employee_number`를 지우고 검증 결과로 다시 채움
  - `entity_id`·`portfolio_id`는 그대로 전달 (화면이 바꾸는 작업 대상 값)
  - API 권한은 업무 데이터 소유 확인을 대신하지 않음 (조직·포트폴리오 권한은 서비스 책임)
- 기록 금지: JWT, 서명 키, 비밀번호, 요청 본문

## 4. [중요] 기존 시스템과의 약속

| # | 약속 | 값 |
|---|---|---|
| 1 | 신원·추적 헤더 이름 | `trace_id`·`user_id`·`entity_id`·`portfolio_id`·`employee_number` (snake_case) |
| 2 | 숫자 헤더 | `user_id`·`entity_id`·`portfolio_id`는 숫자 문자열 (하위 서비스가 숫자 아니면 0으로 읽음) |
| 3 | trace_id | 게이트웨이가 만든 UUID 1개를 같은 이름의 요청 헤더·응답 헤더로, 외부 값은 덮어씀 |
| 4 | 공통 응답 형식 (ApiResponse) | `{"status":"success"\|"error","content":…}` |
| 5 | 오류 칸 | `content = {errorCode, errorMessage, extraMessage}` (camelCase) |
| 6 | 성공 본문 칸 | snake_case (`@JsonNaming(SnakeCaseStrategy)`) |
| 7 | CORS | 설정에 적은 화면 주소만(ADR-038), GET·POST, 모든 헤더, credentials 허용. 하위 서비스 CORS 헤더와 중복 제거 |
| 8 | 로그 한 줄 | `시각(KST, 마이크로초) [레벨] [traceId] [스레드] 메시지` (starter `logback-spring.xml`과 같게) |
| 9 | 지표·헬스 | `/metrics/prometheus`, `/metrics/health/readiness`·`liveness`, 태그 `application` |
| 10 | 서비스 주소 | `http://<서비스명>:8000` |
| 11 | 환경 변수 | `SPRING_PROFILES_ACTIVE`, `DB_URL`·`DB_USER`·`DB_PASSWORD`, `REDIS_HOST`·`REDIS_PORT`, `LOG_LEVEL` 계열 |
| 12 | 관리 API | `POST /api/<자원>/register·modify·cancel`, `GET /api/<자원>/scroll` (keyset: `last_<키>` 요청·`has_next` 응답, PAT-011) |
| 13 | 등록/수정 기록 칸 | `created_by`·`created_at`·`last_modified_by`·`last_modified_at` |

- 하위 서비스 응답 본문은 바꾸지 않고 그대로 전달
- 새 기능 전에 같은 처리를 하는 기존 코드를 먼저 찾음. 기존 패턴과 다르게 해야 하면 구현 전에 사유와 함께 보고. 찾은 패턴은 위 분석 문서에 근거(파일)와 함께 더함
- 근거를 찾지 못한 약속은 만들어 내지 않음 → "모름"으로 적고 사용자에게 원본·권한을 요청

### 기존 구현 참고 문서 (ai-context)

- 위치: `docs/ai-context/` (`docs/`는 `svn:ignore` → SVN 커밋·재배포 없음, Git으로 관리)
- 기능 구현 전 절차
  1. 주제 문서(아래 표)와 `patterns.md`(REUSE·ADAPT·AVOID·INVESTIGATE 판정)를 읽음
  2. 요청 작업과 관련된 기존 구현 패턴을 고름
  3. 문서에 적힌 파일·클래스·줄을 지금 소스에서 확인
  4. 확인된 기존 동작과 게이트웨이 설계안을 나눠 적음 (6절 사실 구분 표기)
  5. 기존 MSA 구현을 그대로 복사하지 않음 → WebFlux·starter 미사용·독립 애플리케이션에 맞는지 먼저 판단
  6. 모듈마다 구현이 다르면 차이를 설명하고, 근거(파일·줄)와 함께 한 가지 방식을 추천
  7. 필요한 정보가 없으면 구현을 지어내지 않고 빈 곳을 보고 (`open-questions.md`에 있는 항목인지 먼저 확인)
- 문서와 소스가 다르면 소스가 기준 → 차이를 보고하고 문서 갱신을 제안
- 한 모듈의 구현을 저장소 전체 관례로 일반화하지 않음 (문서의 "사용 범위" 확인)

| 주제 | 문서 |
|---|---|
| 저장소 구조·빌드·배포 | `repository-overview.md` |
| 패턴 판정 요약 | `patterns.md` |
| 인증 (JWT·쿠키·사용자 조회) | `auth.md` |
| HTTP 헤더·trace_id·오류 처리 | `http-trace.md` |
| API 관례 (계층·엔드포인트·DTO) | `api-conventions.md` |
| Java 작성 관례 (계층별 클래스 모양·lombok·이름) | `code-conventions.md` |
| PostgreSQL·등록/수정 기록 칸·DDL | `persistence.md` |
| Redis | `redis.md` |
| Kafka (게이트웨이 미사용, 참고용) | `kafka.md` |
| 로그·지표·헬스 | `monitoring.md` |
| 관리 화면 (Thymeleaf 선례) | `admin-ui.md` |
| 미해결 질문 | `open-questions.md` |

- 표기 대응: `VERIFIED-SRC` = 확인됨(소스), `VERIFIED-RUN` = 확인됨(실행), `REPORTED` = 보고됨(사용자·문서), `INFERRED`·`UNCONFIRMED` = 가정(확인 전), `[제안]` = 제안. 옮겨 적을 때 등급을 올리지 않음
- 패턴은 `patterns.md`의 `PAT-###`으로 가리킴 (이슈·계획·커밋 본문)
- 근거 순위 = 소스 > ai-context

## 5. [중요] 표준과 다른 점 (승인된 예외만 유효)

| 항목 | 표준 | 이 모듈 | 사유 |
|---|---|---|---|
| 실행 방식 | Spring MVC | Spring Cloud Gateway Server WebFlux | 전달·검사 위주, 하위 서비스 대기 중 스레드를 붙잡지 않음 (API별 장애 격리) |
| starter | 사용 | 사용 안 함 | MVC 전용 + JPA·Kafka·Feign 자동 설정, starter 커밋 = 재배포. 4절 약속을 직접 맞춤 |
| DB 접근 | Hibernate JPA | Spring Data R2DBC + `r2dbc-postgresql` + `r2dbc-pool` (ADR-002 채택, 2026-12-14). JPA·JDBC starter 미사용 | WebFlux 이벤트 루프 블로킹 방지. 접속 URL·테이블·트랜잭션 세부는 ADR-002 U2~U12 결정에 따름 |
| 모듈 분리 | command / query | 한 모듈 | 관리 데이터가 작고 본체와 같은 표를 읽음 |
| 화면 | tradegene-web | Thymeleaf 내장 (2027-01-08까지) | exture 선례, 기존 화면 변경 없음 |
| 하위 호출 | Feign | WebClient | 비동기 |
| 커밋 | 테스트 통과 시 자동 커밋 | 사용자 지시가 있을 때만 | 신규 모듈, 커밋 = 개발 서버 배포 |

- 사용자 승인 상태: (승인일·리비전 기입)
- [중요] 기존 패턴을 그대로 따름. WebFlux 때문에 안 되는 것만 예외로 둠 (2026-12-25 사용자 결정, ADR-018)
  - 작성 방식(클래스 모양, 이름, 주석)의 기준: `/mnt/c/project_if/tradegene`(하나은행)과 `/mnt/c/project_if/tradegene_kdb`가 먼저이고, 그다음이 `tradegene_woori`에서 참고 기준에 맞는 줄
  - 지금 동작하는 약속(헤더, 오류 응답, API 규격)의 기준: `tradegene_woori`. 누가 썼든 그대로 맞춤
  - 다른 이유로 예외를 두려면 구현 전에 사용자에게 물음. 추천하거나 먼저 구현하지 않음. 승인된 예외는 ADR-018에 이유와 함께 적음
  - 근거에는 파일, 줄, "몇 개 중 몇 개"를 적고 `.claude/scripts/check-references.py`로 확인함
  - 두 저장소는 읽기만 하고 그쪽 `CLAUDE.md`는 읽지 않음

## 6. 작업 절차

1. 요구와 완료 기준을 다시 적음 → 목표와 풀려는 문제를 AI가 자기 말로 되풀이해 적고, 사용자가 맞다고 확인하기 전에는 조사·수정을 시작하지 않음 (요구가 분명한 1~2개 파일 작은 수정은 생략 가능)
2. 관련 ai-context 문서와 기존 코드를 읽음 (이 모듈·다른 MSA·starter, 4절 끝 절차)
3. 바뀔 파일·의존을 정리
4. 구현 계획 제시
5. 보안·데이터·동시성·운영 위험을 적음
6. 넓은 변경·삭제·표준 이탈은 구현 전에 승인받음
7. 일관된 가장 작은 단위로 구현
8. 관련 테스트를 돌리고 실제 결과를 보고
9. diff를 다시 보고 의도하지 않은 변경 제거
10. 문서·작업 기록 갱신 (문서 동기화)
    - 이번 작업으로 바뀐 것을 확인: 구조·동작·API·DB 표·설정·운영 절차·결정
    - 9절 "문서 갱신 트리거" 표에 해당하는 문서만 고침 (모든 문서를 매번 고치지 않음)
    - 같은 설명을 여러 문서에 쓰지 않음 → 9절 "기준 문서"에 쓰고 나머지는 링크
    - 같은 주제의 결정이 바뀌면 그 ADR을 고치고, 새 ADR은 주제가 새로울 때만 씀. 필요 없어진 ADR은 사용자 확인 뒤 지움 (이전 내용은 Git 이력, 규칙 = `docs/adr/README.md`)
    - 예상 결과가 아니라 실제 테스트 결과만 적음
    - 완료 보고에 "문서: 갱신한 문서·절 목록 또는 없음" 한 줄 (용어집·인계 문서 포함)

- 하위 agent를 쓰는 경우 (나누는 기준·순서·기록은 메인 세션이 맡음)

  | 단계 | 담당 | 넘기는 것 |
  |---|---|---|
  | 1~5 조사·계획·위험 | architect (읽기만) | 요구·완료 기준·근거·구현 계획·바꿀 파일 |
  | 6 승인 | 사용자 | 승인된 요구·계획·수정 허용 파일 |
  | 7~8 구현·테스트 | developer | 변경 파일·diff·테스트 명령과 실제 결과·미검증 |
  | 9 독립 검토 | reviewer (읽기만, 별도 컨텍스트) | 지적 사항(심각도·근거)·판정 |
  | 10 문서·작업 기록 | 메인 세션 | 노션은 메인 세션만 고침 |

  - reviewer에게는 승인된 요구·계획·실제 diff·테스트 자료를 넘김. developer의 자기평가는 넘기지 않음
  - 계획과 PR 본문 맨 위에 "기존과 다른 점" 표를 둠. 표에 없는 차이가 있으면 reviewer는 `REQUEST CHANGES`
  - `REQUEST CHANGES` → developer 수정 → 재검토. 같은 작업에서 3회를 넘으면 멈추고 사용자에게 보고
  - reviewer가 같은 종류의 문제를 두 번째 지적하면 → 지침(CLAUDE.md·Skill) 문장을 늘리지 않고, 그 문제를 잡는 테스트·정적 검사(ArchUnit·BlockHound 등) 추가를 다음 작업 후보로 사용자에게 보고
  - reviewer의 `APPROVE`는 사용자 승인·커밋 승인·배포 승인이 아님
  - 계획 검토 (5단계 뒤·승인 전, 2026-12-24 사용자 결정): 되돌리기 어려운 결정(인증·신뢰 경계, 4절 약속, DB 표, 운영 전환 방식, 새 ADR)이 있으면 Codex에 1번 검토받음. 작업 도중 그런 결정이 새로 생겨도 같음
    - 1번으로 끝냄. High 지적을 채택해 계획을 고쳤을 때만 1번 더. 문서·테스트만 바뀌는 작업, 작은 수정, 잠정 결정은 생략
    - 외부 전송 확인·읽기 전용은 아래 "다중 리뷰"와 같음. 검토 결과는 사용자 승인이 아님. 절차 = `/gateway-peer-review`
  - 다중 리뷰 (9단계 뒤, 2026-12-21 사용자 결정): Claude Code = 주 도구(분석·구현·1차 검토), 다른 모델 = 읽기 전용 2차 검토
    - 적용 범위: Codex = `src/main` 동작이 바뀌는 작업 (기능·결함 수정·리팩터링, 테스트 기반 코드 포함) 필수. 문서·테스트만 바뀐 작업은 reviewer만. Antigravity = 인증·신뢰 경계 핵심 변경, 또는 reviewer·Codex 의견 충돌 때만
    - 순서: reviewer `APPROVE` → Codex → (해당 시) Antigravity → 메인 세션이 지적을 한 표로 합침 (중복 제거, 지적마다 채택·기각과 근거) → 채택분은 developer 수정 → reviewer 재검토, 같은 도구에 해소 여부 재검토 → 사용자 최종 판정
    - 입력 4가지 = 승인된 요구(완료 조건)·계획(ADR)·실제 diff(`src`만, 서명 키가 든 프로필 설정 파일 제외)·실제 테스트 결과. developer 자기평가는 넘기지 않음
    - 읽기 전용: 검토 도구는 파일을 고치지 않음 (Codex `--sandbox read-only`, Antigravity는 강제 장치가 없어 검토 전후 `git status` 비교). 결과 파일은 메인 세션이 씀
    - 외부 전송 확인: 회사 소스가 외부 서비스로 나가므로 작업마다 처음 호출 전에 요청문·보낼 범위를 보이고 사용자 확인. 같은 작업의 재검토는 보고만
    - 요청 양식·호출 방법·결과 파일 이름 = `docs/reviews/README.md`. 원문 = `docs/reviews/`, 요약 = 노션 tasks `## 검토`
    - 검토 도구의 `APPROVE`도 사용자 승인·커밋 승인이 아님
  - 1~2개 파일의 작은 수정은 agent 없이 메인 세션이 직접 함 (사용자가 지정하면 그대로)
  - Skill (명시 호출만, 절차의 원천은 이 절): `/gateway-feature` = 위 표 순서 진행(`design-review` 인자 = 외부 설계안·ADR 초안을 코드 수정 없이 검증) · `/gateway-security-audit` = 3·4·7·8절 기준 읽기 전용 보안 감사 · `/gateway-peer-review` = 계획 검토 (명시 호출 외에 `gateway-issue` 7단계에서도 부름). 수동 Acceptance Test = `.claude/skills/<이름>/evals/cases.md`

- Superpowers 허용 범위 (보조 단계만). 이슈 시작·기능 개발의 주 흐름은 `gateway-issue`·`gateway-feature`와 이 문서임.

  | Superpowers 흐름 | 이 모듈에서의 처리 |
  |---|---|
  | `brainstorming`·`writing-plans` | 요구 확인·계획 초안에 활용 가능. 사용자 확인·승인 게이트를 건너뛰지 않음 |
  | `using-git-worktrees` | 사용하지 않음. 작업 위치가 이 모듈 한 곳으로 제한됨 |
  | `subagent-driven-development` | 일반 자동 분할·병렬 위임은 사용하지 않음. `.claude/agents/`의 architect·developer·reviewer 역할만 따름 |
  | `test-driven-development` | 승인된 계획·테스트 범위 안에서 적용. 테스트 추가·실행은 작업 지시·승인 범위에 포함된 경우에만 함 |
  | `requesting-code-review` | 자료·심각도·재검토 방식은 이 절의 reviewer 절차를 따름 |
  | `finishing-a-development-branch` | 자동 커밋·병합·푸시는 하지 않음. 사용자가 명시적으로 지시한 경우에만 수행 |

  - 표에 없는 Superpowers 흐름은 자동 적용하지 않음. 적용 여부가 애매하거나 모듈 규칙과 충돌하면 멈추고 사용자에게 확인함.

- 구현 전 게이트웨이 확인 (5단계에서 적음, 못 정한 항목은 가정하지 않고 보고)
  - 이벤트 루프 블로킹 가능성 (7절)
  - 신원 헤더·토큰의 신뢰 경계 (3절)
  - 인스턴스 여러 대에서의 상태 공유·동시성
  - 실패·타임아웃·재시도 동작

- 실행하지 않은 빌드·테스트·배포·성능 측정을 성공으로 보고하지 않음. 서버에서 확인하지 않은 것은 "서버 미확인"
- 사실 구분 표기 (문서·보고 공통)
  - 확인됨: 직접 확인. 근거 종류를 붙임 → 확인됨(소스): 소스·설정, 확인됨(실행): 테스트·서버 결과
  - 보고됨: 사용자 실행 결과·담당자 설명·문서로만 확인, 직접 재현 안 함 → 출처를 함께 적음 (예: 보고됨(12/11 사용자 DevTools)). 확인됨으로 올리려면 직접 다시 확인
  - 결정됨: 사용자 승인을 받은 설계
  - 제안: 승인 전 후보
  - 가정: 확인이 필요한 임시 전제
  - 모름: 근거 부족
  - 가정을 확인 없이 사실로 바꿔 적지 않음

## 7. 코드 규칙

- 패키지 뼈대 = 기존 command 모듈 표준 (`com.tradegene.api_gateway.commandservice` 아래)
  - `application/{dto, service, ports/{in, out}}` · `domain/{code, dto, model, service}` · `infrastructure/{config, adapter/{web, proxy, database, messaging/{in, out}, dto}}`
  - 의존 방향: adapter(web) → UseCase(ports/in) → application service → domain service → Reader/Store 포트(ports/out) → adapter(database·proxy·messaging). domain은 infrastructure에 의존하지 않음 (ArchUnit 테스트로 강제, P2-1 SKEL-010)
  - 공통 예외·응답 클래스 = starter와 같은 배치로 `commandservice` 밖에 둠 (ADR-019): `com.tradegene.api_gateway.exception` = `ErrorInfo`·`DomainException`·`ErrorDto`·전역 예외 처리, `com.tradegene.api_gateway.web` = `ApiResponse`, `com.tradegene.api_gateway.base` = `BaseEntity`, `com.tradegene.api_gateway.utils` = `CommonUtil`, `MapperUtil`. 팀에서 `domain/model`은 DB 표·엔티티에 대응하므로 예외를 두지 않음. 네 패키지는 `commandservice`에 의존하지 않음 (ArchUnit)
  - 엔티티는 `BaseEntity` 상속, Store는 `save(entity)`, `StoreImpl`은 저장만 함. 값 설정과 검사는 도메인 서비스 (ArchUnit)
  - 게이트웨이 필터: `infrastructure/adapter/gateway`
  - 관리 API: `adapter/web`, 하위·사용자 조회 호출: `adapter/proxy`, 저장: `adapter/database`, Redis 신호: `adapter/messaging`
  - 이름: `…UseCase`·`…UseCaseInput/Output`·`…DomainService`·`…Reader/Store(Impl)`, 생성자 주입 (`@RequiredArgsConstructor`), 설정 값은 `@Value` 필드 → 계층별 클래스 모양(lombok 조합·DTO·오류 enum·logger·주석·import·서비스 빈 애노테이션)은 `docs/ai-context/code-conventions.md`, 기계로 확인하는 항목은 ArchUnit (ADR-018)
- 인증·라우팅·정책 관리·관측은 서로 다른 필터·서비스로 나눔
- [중요] 이벤트 루프에서 블로킹 호출 금지
  - 하위 HTTP 호출은 WebClient, Redis는 reactive 클라이언트
  - JDBC·JPA·`block()`·`Thread.sleep`·동기 파일 I/O를 요청 경로에 두지 않음. 불가피하면 검토된 설계로 `Schedulers.boundedElastic()`에 격리하고 이유를 주석에 적음
  - 테스트에 BlockHound 설치 → 블로킹 검출 시 실패
- 정책 동기화: Redis Pub/Sub 신호를 놓쳐도 맞도록 주기적 재적재를 함께 둠. 원천은 DB
- DDL은 팀 `0.etc` 관례를 따름 (칸 NULL·NOT NULL·CHECK·FK 생략, 2026-12-14 사용자 결정). 불변 조건은 애플리케이션 검증과 테스트로 지킴 (DDL은 참고 초안까지, 작성·실행 = 사용자)
- 요청 처리는 상태를 두지 않음 (인스턴스 여러 대 기준, 공유 상태는 Redis·DB)
- 하위 서비스 호출 자동 재시도는 GET만. 주문·변경 요청(POST 등)은 재시도하지 않음
- 외부 호출은 타임아웃 필수
- 로그: MDC 대신 메시지에 `trace_id`를 넣거나 Reactor context-propagation 사용. 접근 로그 전용 logger만 INFO
- 오류 코드: 4자리 숫자 코드, starter `ErrorInfo`에 추가하지 않음. 범용 오류(필수 누락·업무 규칙 위반·입력값 오류·시스템 오류)는 starter 값을 같은 뜻으로 재사용, 게이트웨이 고유 상황은 1xxx (ADR-014). `extraMessage` = starter와 같게 예외 문구 (`DomainException`은 `문구 - 추가`, 처리하지 못한 예외는 원문, ADR-019·020). 코드 표의 기준 = `guide/api.md` 오류 코드 절 (코드를 더하거나 바꾸면 그 표와 ADR을 고침)

- 설정 파일 = 팀 관례 `.properties` (`application.properties` = 로컬, `application-dev`·`-prod`·`-test.properties` = 환경별, 2026-12-15 사용자 지적으로 yml에서 바꿈). 빈 패키지용 `package-info.java`는 두지 않음 (폴더는 첫 클래스가 생길 때 만듦). 들여쓰기 공백 4칸. 비밀 값(DB 비밀번호 등)은 환경 변수·Secret에서만 읽음, 소스·설정 파일·로그에 두지 않음. 예외: JWT 서명 키는 기존 common·auth처럼 `application-<프로필>.properties`에 값으로 둠 (SVN에는 올림, Git에는 키가 든 dev·test·prod 설정 파일을 넣지 않음, ADR-029, 2026-12-22 사용자 결정). 로그에는 어떤 비밀 값도 남기지 않음
- 시각: 기록 = 실제 시각, 표시·업무 문자열 = 한국 시각. DB의 등록/수정 시각 = 한국 시각 (ADR-002). 컨테이너는 UTC → 모듈 단독으로 JVM 시간대를 바꾸지 않음
- 답변·문서·커밋 메시지·주석은 한글, 식별자·코드값과 커밋 종류 표시(`feat`·`docs` 등)는 영어 (10-4·10-5절). 주석·테스트 이름에 버전·날짜를 적지 않음

## 8. 빌드·테스트

```bash
cd api_gateway
./gradlew --offline build          # 테스트 포함
./gradlew test --tests '*<테스트 이름>*'
./gradlew bootRun --args='--spring.profiles.active=local'
```

- `tradegene-starter` jar 선행 빌드 불필요 (starter 미사용)
- 커밋 전 전체 테스트는 WSL에서 JDK 17로 `./gradlew --offline build` (DB 테스트에 Docker가 필요하고 서버도 리눅스임). Windows(`cmd.exe /c "gradlew.bat --offline build"`)는 보조이고, 건너뛴 테스트는 통과로 세지 않음. 테스트 JVM은 UTC (`build.gradle`, 컨테이너와 같은 시간대에서 로그 KST 확인)
- Jenkins는 `build -x test` → 커밋 전 로컬 테스트 결과가 유일한 검증
- 밖으로 나가는 통신 없음: 하위 서비스·사용자 조회는 가짜 서버, `RANDOM_PORT`, Redis·DB는 로컬 대체
- 형태: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureWebTestClient` + `@DynamicPropertySource`
- 결함은 재현 테스트 먼저 (수정 전 실패 확인)
- 범위: 커밋 전 = 바뀐 부분과 관련 테스트, 묶음마다 전체 1회. gradle은 한 번에 하나
- 보안·실패 경우를 테스트에 포함: 토큰 없음·만료·서명 불일치·발급처 불명, 신원 헤더 위조, 사용자 조회 실패·시간 초과, 하위 서비스 장애
- 테스트용 토큰은 테스트 안에서 만든 테스트 키로 서명 (실제 서명 키 사용 금지)
- 공용 개발 서버에서 신원 헤더 위조 테스트를 하지 않음 → 로컬 테스트로만 확인
- 테스트 뒤 생기는 `logs/`는 지움

## 9. 문서

- 모듈 폴더 안 문서 커밋 = 재배포 → SVN에는 문서를 올리지 않음 (2026-12-16 사용자 결정: 팀은 SVN에 소스만 올림, 기존 서비스에 README 관례 없음, 회사용 인계 문서는 추후 팀 노션 등에 만듦). `README.md`·인계 문서(`guide/`)·`CLAUDE.md`·`docs/`는 Git으로만 관리 (`svn:ignore`, 10절)
- [중요] 인계 문서 (제3자용, 2026-12-11 사용자 결정)
  - 목적: 프로젝트가 끝난 뒤 소스를 인계받는 회사 개발자가 문서만 보고 아래 질문에 답할 수 있게 함
  - 위치: README = 모듈 폴더, 나머지 = `guide/` (둘 다 Git만, SVN 제외)
  - 커밋: 해당 코드와 같은 작업의 Git 커밋에 넣음

  | 문서 | 내용 | 원천 | 작성 시점 (WBS) |
  |---|---|---|---|
  | `README.md` | 개요·업무 배경·주요 기능·스택·실행·빌드·테스트 실행·문서 목록 (상세는 다른 문서로 연결) | 이 문서 1·8절 | P2-1 초안, 1/8 마무리 |
  | `guide/architecture.md` | 구성·요청 흐름·기존 MSA와의 약속·핵심 결정 요약 | Notion 설계 문서, 이 문서 4절, ADR 결론 | P2-2 |
  | `guide/authentication.md` | 발급처·Claim·검증 순서·신원 헤더 교체(제거·유지)·사용자 조회 | 이 문서 3절, 완료 조건 AUTH | P3-1 ~ P3-5 |
  | `guide/api.md` | 관리 API 규격·요청/응답 예시·오류 코드표·DB 표·DDL·인덱스 | 완료 조건 REG, 오류 코드 결정 (P1-3·ADR-014) | P1-2·P1-3, P4-2 |
  | `guide/configuration.md` | 환경 변수·`application*.properties`·정책 설정 값 | helm 요청 내용 | P2-4, P4-6 ~ P4-8 |
  | `guide/runbook.md` | 배포(helm·HTTPRoute·Jenkins)·기동·종료·장애 대응·우회·원복·자주 나는 문제 | 적용·운영 가이드 (P6-3) | P2-4 초안, P6-3 완성 |

  - 묶은 것: Database → `api.md`, Deployment·Troubleshooting → `runbook.md`, Testing → 완료 조건(GitHub 이슈, 처음 작성 = Notion 2.2)·테스트 결과 + README 테스트 실행 방법, Glossary → `docs/glossary.md` (인계용이 필요하면 회사 소스 내용 없는 사본을 `guide/`에)
  - 인계 점검표 (1/8 검토 때 새 세션이 문서만 읽고 답하는지 테스트)

  | 질문 | 답할 문서 |
  |---|---|
  | 이 모듈은 왜 존재하는가 / 어떻게 실행하는가 | README |
  | 기존 MSA와 어떤 방식으로 통신하는가 | architecture |
  | JWT는 어느 발급처의 어떤 Claim을 검증하는가 / 어떤 헤더를 제거·유지하는가 | authentication |
  | API 정책을 바꾸려면 / 새 API를 추가하려면 | api (관리 API) + runbook (절차) |
  | Redis 장애 때 / Gateway 장애 때 우회 | runbook |

  - 작성 규칙
    - 문서 갱신은 해당 작업의 완료 조건에 포함 (예 P3-1 완료 = `authentication.md` 해당 절 포함)
    - 같은 내용은 한 문서에만 쓰고 다른 문서는 링크 (설계 = architecture, 사용 = api, 운영 = runbook, 개념 = glossary)
    - 확인됨·결정됨만 적음. 미결은 "미결"로 표시 (6절 표기)
    - 비밀 값·IP를 적지 않음 → 환경 변수 이름만
    - 원천 순위: 인계 문서 = 구현·운영 기준, Notion 설계 문서 = 설계 배경 (링크). Notion은 인계자가 못 볼 수 있어 핵심 결정은 architecture에 요약
  - 작업 완료 보고에 "인계 문서: 갱신한 문서·절 또는 없음" 한 줄
- `docs/verification/`은 ai-context 검증 질문지·정답 기준 → 검증받는 세션은 열지 않음
- `docs/proposals/`는 첫 제안 기록과 DDL 초안
- 용어집·학습 문서
  - 용어집 = `docs/glossary.md` (용어·정의·이 프로젝트에서의 의미·학습 문서), 학습 문서 = `docs/learning/<주제>.md` (정의·존재 이유·작동 원리·적용·관련 코드·대안·실패 시나리오·면접 설명·관련 용어)
  - 갱신 시점
    - 설계·ADR·코드에 새 기술 용어를 처음 쓸 때 → 용어집에 행 추가
    - 그 개념을 쓰는 코드를 구현한 작업에서 → 학습 문서의 관련 코드(클래스·메서드·설정·테스트)와 실패 시나리오를 채움 (작업 완료 조건에 포함)
    - 학습 문서는 설계 판단에 쓰인 개념만 (우선순위 P0 → P1 → P2, `docs/glossary.md` 2절)
  - 작업 완료 보고에 "용어집: 추가·갱신한 용어 또는 없음" 한 줄
  - 정의는 공식 문서 기준으로 쓰고 출처를 붙임. 확인하지 못한 설명은 6절 표기(가정·모름)
  - GitHub에 올라가는 문서(`docs/` 전체·`guide/`·README) → 비밀 값(서명 키·토큰·비밀번호)·IP·고객사 운영 설정을 쓰지 않음 (커밋 전 검사)

| 문서 | 위치 |
|---|---|
| 기존 구현 참고 (주제별, 최신) | `docs/ai-context/` |
| 설계 검토·보안 감사 보고서 | `docs/reviews/` |
| 용어집·학습 문서 | `docs/glossary.md`·`docs/learning/` |
| 설계 결정 기록 (ADR) | `docs/adr/` |
| 설계·결정 기록·작업 기록 | 작성자 관리 문서 |
| 인계 문서 | `guide/` |
| 적용·운영 가이드 | `guide/runbook.md` |

- 결정·동작·확인된 사실·운영 절차가 바뀌면 해당 문서를 함께 고침 (6절 사실 구분 표기)
- 문서 갱신 트리거 (6절 10단계, 해당하는 행만)

| 바뀐 것 | 갱신 문서 |
|---|---|
| 구성·요청 흐름 | `guide/architecture.md` + ADR(새 결정이면) + 노션 설계 문서(사용자 확인 뒤) |
| 기술적 결정 | ADR (`docs/adr/`) + 노션 결정 기록(ADR) DB 행 (ADR을 만들거나 상태·내용이 바뀐 그날 반영, 관련 tasks 연결, GitHub 언급 없이) + 노션 tasks 해당 행 "결정" 절 1줄 (요약·ADR 번호만) |
| 관리 API·오류 코드 | `guide/api.md` (+ README 기능 목록이 바뀌면) |
| JWT·인증·신원 헤더 정책 | `guide/authentication.md` + ADR(결정이면) + 용어집(새 용어면). 규칙이 바뀌면 이 문서 3절 (사용자 확인 뒤) |
| DB 표·DDL·인덱스 | `guide/api.md` DB 절 + DDL 참고 초안 (작성·실행 = 사용자) |
| 설정·환경 변수 | `guide/configuration.md` |
| 배포·기동·장애 대응·우회·원복 | `guide/runbook.md` |
| 빌드·실행·테스트 실행 방법 | `README.md` |
| 테스트 시나리오·완료 조건 | GitHub 이슈 본문의 완료 조건 |
| 작업 완료 | 이슈 체크·보드 상태 + 노션 tasks 행 상태·완료일 + 그날 작업일지 |
| 새 기술 개념 | `docs/glossary.md` + `docs/learning/` |
| 기존 시스템 사실을 새로 확인 | `docs/ai-context/` (+ PAT 카드) |

- 기준 문서 (같은 내용은 여기에만 쓰고 나머지는 링크·요약)
  - 결정 근거 = ADR. 노션 결정 기록(ADR) DB = ADR 사본 (`docs/adr/`와 같은 목록·상태를 늘 유지), 노션 tasks "결정" 절 = 한 줄 요약 + ADR 번호, `guide/architecture.md` = 결론 요약, 노션 설계 문서 = 회사용 배경
  - 완료 조건·테스트 시나리오 = GitHub 이슈. 노션 tasks 본문 "완료 조건" = 사본
  - 일정 = 노션 tasks (계획일·완료일), 진행 상태 = GitHub 프로젝트 보드
  - 기존 시스템 사실 = `docs/ai-context/`. 이 문서 4절 = 요약
  - 사용·운영 방법 = `guide/`
- ADR 규칙 = `docs/adr/README.md` (한 ADR = 한 결정, 템플릿·상태 값·목록)

## 10. [중요] 형상 관리 (SVN·Git)

### 10-1. 역할

| 항목 | SVN | Git |
|---|---|---|
| 저장소 | 회사 SVN `tradegene_woori/api_gateway` | 개인 GitHub private `greenkey20/api-gateway` |
| 목적 | 회사 개발 서버 반영·공식 형상 관리 (기준) | 개인 개발 이력·AI 작업 추적·문서 |
| 추적 범위 | 모듈 소스(`src/main`)·빌드 설정. `src/test`·`README.md`·`guide/`·`CLAUDE.md`·`CLAUDE.local.md`·`.claude/`·`docs/`는 제외 (`svn:ignore`). 테스트는 팀 관례대로 SVN에 올리지 않음 (2026-12-15 사용자 결정) | `api_gateway` 폴더만 (저장소 루트 = 모듈 폴더), `src/test` 포함. 그 밖의 `tradegene_woori` 폴더는 추적 안 함 |
| 커밋 단위 | 검토·반입 가능한 단위 | 작고 자주 |
| 브랜치 | 회사 운영 규칙 준수 | 이슈마다 `main`에서 `<type>/<이슈번호>-<짧은 영문>` 브랜치 (type = 10-5절, 예 `feature/8-static-route-test-base`) → PR로 `main`에 합침. `main`에 바로 커밋·push하지 않음 (2026-12-21 사용자 결정) |
| 배포 | 커밋 = 개발 서버 자동 배포 (Jenkins 잡 생성 뒤부터) | 배포와 무관 |

- 두 저장소 모두 토큰·비밀번호·고객 데이터·운영 설정을 넣지 않음 (private 저장소여도 같음)
- JWT 서명 키: SVN에는 기존 MSA처럼 `application-<프로필>.properties`에 넣어 올림, Git에는 넣지 않음 (그 설정 파일들 `.gitignore`, ADR-029)

### 10-2. AI 권한

| 작업 | 정책 |
|---|---|
| 코드 수정·로컬 테스트 | 승인된 계획 범위 안에서 AI가 수행 |
| 변경 파일·diff 보고, 커밋 메시지 제안 (Git·SVN) | AI가 수행 |
| Git commit·push·PR | 이슈 브랜치에서. AI가 커밋 파일 목록·메시지를 먼저 보여 주고 사용자가 확인한 뒤 AI가 commit·push·PR 생성 (확인 범위만, 2026-12-15·12-21 사용자 결정). push는 WSL에 GitHub 인증이 없어 Windows Git(`/mnt/c/Program Files/Git/cmd/git.exe`)으로, PR은 `gh pr create` (본문 = 이슈 연결 `Closes #N`·바뀐 것·테스트 결과·미검증·reviewer 판정) |
| PR merge | 사용자가 GitHub에서 직접 (AI는 merge하지 않음, 2026-12-21 사용자 결정) |
| SVN commit | 사용자가 직접 함 (2026-12-15 사용자 결정). AI는 파일 목록·메시지 초안까지. 순서 = PR merge 뒤 (검토를 마친 소스만 개발 서버로) |
| 서버 배포 (Jenkins·kubectl·helm) | 하지 않음 (2절) |

- 테스트 성공 뒤 AI가 지시 없이 알아서 Git commit하지 않음 → AI의 수정 품질·범위 통제를 먼저 확인하기 위함
- 확인을 받아 실행할 때도 10-3절 확인(diff·관계없는 파일·비밀 값)을 거치고, 커밋한 파일·해시·push 결과를 보고
- 상위 `tradegene_woori/CLAUDE.md`의 모듈 목록에 `api_gateway`를 넣는 일은 사용자가 직접 처리 (AI는 그 문서를 읽지 않음)

### 10-3. 커밋 전 확인

- `git status`·`git diff`·`svn status -u` 모두 확인
- 경로를 명시해 이 모듈만. 관계없는 파일은 넣지도 고치지도 않음

### 10-4. SVN 커밋 메시지 (종류만 영어, 내용 한글)

- 첫 줄: `<type>: 무엇을` — type은 10-5절 표, `[api_gateway]` 같은 모듈 접두어는 붙이지 않음 (2026-12-21 사용자 결정). tasks ID(`P?-?`)는 넣지 않음 (개인 작업 관리용 번호, 2026-12-23 사용자 결정). 예 `feat: common JWT 서명·만료 검증`
- 본문 `- ` 목록: 운영에 영향 있는 변경만 2~3줄 (기동 조건·설정 키·임시 처리처럼 배포 뒤 서버 동작이 달라지는 것). 코드 주석·Git 기록에 있는 세부·결정 근거는 쓰지 않음 (SVN 로그 = 배포 기록, 2026-12-23 사용자 결정). 테스트 결과 줄은 넣지 않음 (테스트 코드를 SVN에 올리지 않으므로 팀에 공개하지 않음, 테스트 결과는 Git PR·노션 tasks에)
- `Co-Authored-By:` 줄을 넣지 않음 (SVN 커밋은 사용자가 직접 확인하고 함, 2026-12-23 사용자 결정)
- GitHub 주소·이슈 번호를 넣지 않음
- UTF-8 파일로 작성 → `svn commit -F <파일> --encoding UTF-8 <경로>` (콘솔 인코딩으로 메시지가 깨진 선례 있음)

### 10-5. Git 커밋 메시지 (종류만 영어, 내용 한글)

- 형식: `<type>(<scope>): <한글 요약>`, 본문 `- ` 목록(한글), 끝에 `#이슈번호`·`Co-Authored-By:` 줄 (Claude 작업분)

| type | 의미 | 예시 |
|---|---|---|
| feat | 기능 추가 | `feat(auth): common JWT 검증 추가` |
| fix | 결함 수정 | `fix(auth): 만료 토큰 거절` |
| refactor | 구조 개선 | `refactor(policy): 정책 판정기 분리` |
| test | 테스트 추가 | `test(auth): 서명 불일치 경우 추가` |
| docs | 문서 작성 | `docs(architecture): 게이트웨이 흐름 기록` |
| build | 빌드·의존성 | `build: 게이트웨이 의존성 설정` |
| chore | 기타 유지보수 | `chore: gitignore 갱신` |

- 좋은 예

  ```
  feat(auth): JWT 서명·만료 검증

  - common 발급처 토큰 검증 추가
  - 만료(exp) 클레임 검사
  - 형식이 틀린 토큰 거절
  - 서명 불일치 단위 테스트 추가
  ```

- 쓰지 않음: `update`·`fix`·`test`·`수정`·`최종`·`진짜최종`처럼 무엇을 바꿨는지 알 수 없는 메시지

### 10-6. 넣지 않는 것

- SVN (`svn:ignore`): `src/test/` (`src` 폴더의 `svn:ignore`에 `test`), `.git`, `.gitignore`, `README.md`, `guide/`, `CLAUDE.md`, `CLAUDE.local.md`, `AGENTS.md`, `.claude/`, `docs/`, `build/`, `logs/`, 로컬 설정, 서명 키·토큰·비밀번호·고객 데이터·운영 설정
- Git (`.gitignore`): `CLAUDE.local.md`, 빌드 산출물, Jenkinsfile·helm values, 비밀·운영·로컬 설정

## 11. 완료 기준

- 승인된 요구와 구현이 맞음
- 관련 테스트를 실제로 돌렸고 결과·한계를 적음
- 관계없는 파일 변경 없음 (diff 확인)
- 보안·실패 경우를 검토함
- 관련 문서·작업 기록 갱신
- 남은 위험·후속 작업을 목록으로 적음
