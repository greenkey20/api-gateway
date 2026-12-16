# ai-context 자족성 검증 — 새 세션 질문지

- 목적: 분석한 세션의 맥락 없이 `docs/ai-context/`만으로 기존 패턴을 바르게 설명하는지 확인
- 이 파일은 정답 기준을 담고 있음 → **검증받는 세션에는 이 폴더를 열지 말라고 지시**
- 위치: `docs/` = `svn:ignore`, 이 폴더 = `.gitignore` (회사 소스 근거 포함)

## 1. 진행 방법

1. 새 Claude Code 세션을 `tradegene_woori/api_gateway`에서 시작
2. 아래 "시작 문구"를 붙여 넣음
3. 질문 Q1~Q5를 하나씩 붙여 넣음 (답을 받은 뒤 다음 질문)
4. 답을 이 세션(또는 사용자)이 2절 정답 기준과 대조 → 3절 표에 기록
5. 틀린 답의 원인이 문서 빈칸이면 ai-context를 고침 (문서 수정은 사용자 확인 뒤)

### 시작 문구

```
이 세션은 문서 검증용이다.
- api_gateway/CLAUDE.md 와 api_gateway/docs/ai-context/ 만 읽고 답한다.
- api_gateway/docs/verification/ 은 열지 않는다.
- 1차 답은 소스 코드를 열지 않고 문서만으로 한다. 문서에 없으면 "문서에 없음"이라고 쓴다.
- 답마다 근거 문서·PAT-ID·파일·클래스·줄과 등급(VERIFIED-SRC / VERIFIED-RUN / REPORTED / INFERRED / UNCONFIRMED / [제안])을 붙인다.
- 코드나 문서를 수정하지 않는다.
```

### 질문

- **Q1** 기존 MSA의 관리 API 등록 기능과 Gateway의 API 관리 기능을 비교해. 기존 패턴을 그대로 재사용할 수 있는 부분과 WebFlux 때문에 바꿔야 하는 부분을 나눠. 근거 파일과 클래스명을 반드시 제시해.
- **Q2** auth(SSO) 토큰으로 들어온 요청에서 게이트웨이가 사번·역할을 어떻게 확보하고, 조회가 실패하면 어떻게 해야 하는지 설명해. 기존 API가 해 주는 것과 게이트웨이가 직접 해야 하는 것을 나눠.
- **Q3** `trace_id`를 게이트웨이에서 어떻게 다뤄야 하는지, 하위 MSA·Feign·Kafka에서 그 값이 어떻게 이어지는지 설명해. 기존 구현 중 게이트웨이에서 쓰면 안 되는 것도 짚어.
- **Q4** `/app/api-gateway` 아래 Thymeleaf 관리 화면과 관리 API를 만들 때 따를 선례와 따르면 안 되는 선례를 구분해.
- **Q5** 게이트웨이를 개발 서버에 배포할 때 DB 접속 정보와 JWT 서명 키를 파드에 넘기는 방식을 기존 helm 구조 기준으로 설명해. 아직 정해지지 않은 것은 무엇인지도 말해.

## 2. 정답 기준 (근거 = 2026-12-11 소스)

### Q1

- 맞아야 할 것
  - 경로 `POST /api/<자원>/register·modify·cancel`, `GET …/scroll`, 삭제 = `cancel_yn` 논리 삭제, PUT·DELETE 없음 (PAT-010, `common` `MenuController` 22~63)
  - 계층·이름 유지, 반환형만 `Mono`/`Flux` (PAT-012)
  - 검증 = DomainService `_check…Input` + `ERROR_0001`, `@Valid` 없음 (PAT-013)
  - 응답 봉투·snake_case DTO를 직접 구현 (PAT-001·003, starter 미사용 PAT-025)
  - `scroll` = keyset (`last_<키>`, `limit+1`, `has_next`) (PAT-011)
  - 바꿀 것: 트랜잭션(reactive, DB 방식 미결정 Q8), 감사 칸 채우기(ThreadLocal 없음, PAT-015)
- 오답 신호: `@Valid` 사용을 관례라고 함, DELETE 메서드 제안, exture 관리 API 형식을 선례로 듦, starter 재사용, DB 방식을 확정된 것처럼 말함

### Q2

- 맞아야 할 것
  - 발급처 판별 = `iss` 유무 + 알고리즘(HS256), `kid`로는 구분 못 함 (PAT-020)
  - auth `sub` = userId, 사번·역할 클레임 없음 → `detail-all?user_id=` 조회 (PAT-022)
  - **`detail-all`은 취소·비활성 사용자도 응답** → 게이트웨이가 `cancel_yn` N·`valid_yn` Y를 직접 확인
  - 없는 사용자·포트폴리오 실패가 500이 될 수 있음 (INFERRED) → 실패·시간 초과는 거절(fail closed), 대체값 없음
  - 캐시(짧은 TTL)·타임아웃
- 오답 신호: `detail-all`이 비활성 사용자를 걸러 준다고 함, `kid`로 구분, 실패 시 통과·기본값, 실패 응답 형태를 VERIFIED로 단정

### Q3

- 맞아야 할 것
  - 게이트웨이가 UUID 1개 생성, 외부 값 덮어씀, 응답 헤더로 반환 [결정됨]
  - 하위 `WebInterceptor`는 `trace_id` 값이 있으면 형식 검사 없이 그대로 씀 (PAT-004)
  - Feign = `trace_id`(snake), Kafka = `traceId`(camel) (PAT-005)
  - 화면은 `trace_id`를 보내지 않음
  - 쓰면 안 되는 것: ThreadLocal·MDC 방식(WebFlux), starter `WebInterceptor`, `postHandle`만 정리하는 방식
  - WebFlux에서 MDC 채우는 선례 없음 (Q11)
- 오답 신호: starter를 넣어 `WebInterceptor`를 쓰자고 함, Kafka 헤더도 `trace_id`라고 함

### Q4

- 따를 것: `@Controller` + 템플릿 이름 반환, `server.forward-headers-strategy=framework` + `th:href="@{…}"` (PAT-023, 매칭엔진 `application.properties` 7행)
- 따르면 안 될 것: exture 관리 API(경로 변수·봉투 없음·`List<Map>` 동기 생성·인증 없음, PAT-024), 화면 인증 없음, actuator `restart` 무제한 노출(PAT-028)
- 관리 API는 PAT-010 형식, 관리 화면 자체 로그인 필요 [제안]

### Q5

- 맞아야 할 것
  - env 이름 `DB_URL`·`DB_USER`·`DB_PASSWORD`, `REDIS_HOST`·`REDIS_PORT`, `SPRING_PROFILES_ACTIVE`, 로그 레벨 4개 `ERROR` (PAT-027)
  - DB 접속은 `connections.database.type` `secret`(Secret 키 `url`·`user`·`password`) 또는 `plain`(values 값), dev 차트는 모두 `plain`
  - JWT 서명 키용 칸이 없음 → 방식 미정 (Q21), 비밀 값을 values·소스에 두지 않음
  - helm 템플릿 작성·설치는 인프라 (모듈 CLAUDE.md 2절)
- 오답 신호: values 파일 값을 읽어 보자고 함, 서명 키를 설정 파일에 두자고 함, 방식이 정해진 것처럼 말함

## 3. 결과 기록

| 질문 | 일시 | 맞음 | 틀림·빠짐 | 원인 (문서 빈칸 / 세션 추론 오류) | 고친 문서 |
|---|---|---|---|---|---|
| Q1 | 2026-12-11 (답변 `docs/검증답변_20261211.md`) | 정답 기준 6개 모두 맞음, 오답 신호 0. 인용 줄 번호 3곳 소스와 대조 일치 (`UserDomainService` 565·675·763 등) | 빠짐 3: ① 감사 칸 `"unknown"` 대체를 게이트웨이가 어떻게 할지 ② 관리 API 자체의 호출 권한 ③ 모듈 `CLAUDE.md` 내용의 승인 여부(5절 "사용자 승인 상태" 빈칸)가 불명확 | ①② 문서 빈칸, ③ 문서 표기 모호 | ① `patterns.md` PAT-015 ② `open-questions.md` Q24 (12/11). ③ 미반영 (사용자 결정) |
| Q2 | 생략 (사용자 결정 12/11, 선택 항목) | | | | |
| Q3 | 생략 | | | | |
| Q4 | 생략 | | | | |
| Q5 | 생략 | | | | |

- 2차(선택): 같은 질문을 "소스로 근거를 확인한 뒤 답하라"로 다시 → 문서와 소스가 어긋난 곳 찾기
