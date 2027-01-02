# 미해결 질문·확인 필요

| # | 질문 | 왜 중요한가 | 확인 방법·대상 | 관련 문서 |
|---|---|---|---|---|
| Q1 | 운영의 서명 키·issuer·유효시간이 저장소 설정과 같은지 | 게이트웨이 발급처별 검증 설정 | 인프라 (환경 변수 덮어쓰기 여부) | auth.md |
| Q2 | common·auth가 같은 DB의 같은 `users` 표를 읽는지 | 사용자 유효성 기준 일치 | 인프라·`DB_URL` 값 (값 노출 없이) | auth.md |
| Q3 | SSO 완료 뒤 브라우저에 `jwt_token`이 남는지 (REPORTED: 12/11 사용자 DevTools 확인 때 없었음) | 화면 요청 신원 확인 방식 | 개발 서버 SSO 로그인 후 DevTools (IP 가림) | auth.md |
| Q4 | common JWT 필터 검증 동작이 발급 쪽과 일치하는지, 의도인지 | 하위로 토큰을 넘길지 결정 | common 담당 확인 또는 로컬 재현 | auth.md |
| Q5 | 화면 SSO 세션 생성 때 사용자 식별 값의 신뢰 경계 | 화면 요청 신원 확인 방식 (1/8 이후 결정) | 화면 담당 확인 (화면 변경은 사용자 승인 필요) | auth.md |
| Q6 | 기존 MSA에 역할 기반 업무 권한 검사가 있는지 (화면 메뉴 권한만인지) | API 권한 모델 범위 | `getRoleId`·menu-authority 사용처 조사 | auth.md |
| Q7 | 두 쿠키가 함께 오는 경우가 실제로 있는지 (규칙은 결정됨 2026-12-14 ADR-011: Bearer 우선, 쿠키 둘이면 거절. 실제 공존 관찰은 미결 → 재검토 조건) | 발급처 우선순위 규칙 | 개발 서버 관찰 | auth.md |
| Q8 | (해결 2026-12-14) DB 접근 방식 = R2DBC (ADR-002 채택). 하위 미결 U2~U12는 ADR-002 4절 | — | — | persistence.md |
| Q9 | (해결 2026-12-24) `tagw`는 SQL과 `@Table`에 직접 적음. DB 계정은 다른 서비스와 같은 `DB_USER`, 권한은 스키마 USAGE와 표 3개의 SELECT, INSERT, UPDATE | — | — | persistence.md, ADR-002 U10 |
| Q10 | (해결 2026-12-14) 개발 서버 배포 차트 → 인프라에 위임 (차트 선택·작성·설치 = 인프라). 배포 부탁 때 "기존 MSA와 같은 namespace" 한 마디 덧붙임 (`http://<서비스명>:8000` 호출 전제) | — | — | repository-overview.md |
| Q11 | (해결 2026-12-24) WebFlux에서 traceId를 로그에 채우는 방식 → 로그를 남기는 순간에만 MDC에 넣음 (P3-5) | — | — | monitoring.md |
| Q12 | (해결 2026-12-11) `algorithm_matching_engine`의 `management.*` 설정 위치 → 기본 설정 파일. 참고 대상이 아님 | — | — | monitoring.md |
| Q13 | `common_query`가 `common-query` Feign 키를 가진 이유 | 의존 구조 이해 (게이트웨이 영향 작음) | 소스 확인 | repository-overview.md |
| Q14 | (해결 2026-12-14) Redis 장애 동작 결정: 사용자 조회 캐시는 Redis 미사용(ADR-012), 사용량 제한 1/8까지 통과(ADR-013), 정책 동기화는 주기적 재적재로 계속(ADR-013 4절). 조사 결과 저장소에 Redis 장애 처리 관례 없음(참고 모듈은 예외 전파·타임아웃 미설정). 명령 제한 시간 500ms와 재구독 동작은 P4-6에서 정하고 확인함(ADR-040). 남음: 사용량 제한에 더 짧은 값이 필요한지(P4-7), 공용 Redis 여부 | 게이트웨이 Redis 장애 처리 | — | redis.md |
| Q15 | starter를 WebFlux에 넣으면 실제로 기동 실패하는지 | starter 미사용 근거 보강 (결정에는 영향 없음) | 로컬 기동 테스트 (선택) | http-trace.md |
| Q16 | (해결 2026-12-24 ADR-038) CORS 허용 주소 = 설정에 적은 화면 주소만. 운영 화면 주소는 정해지면 채움 (L-2) | — | — | http-trace.md |
| Q17 | 사용자 조회(`detail-all`) 캐시: TTL 값, 같은 사용자 동시 요청의 중복 조회 묶기 (캐시 위치 = 인스턴스 메모리로 결정됨 2026-12-14 ADR-012, TTL·묶기는 P3-4) | 사용자 조회 부하·캐시 일관성 | 설계 결정 | auth.md |
| Q18 | 숫자 헤더(`entity_id`·`portfolio_id`) 형식·범위 검증을 게이트웨이에서 할지 | 잘못된 값 전달 방지 (하위는 숫자 아니면 0으로 읽음) | 설계 결정 | http-trace.md |
| Q19 | GET 자동 재시도 대상: 부작용 있는 GET이 있는지 | 재시도 안전성 | 연결 대상 조회 API 소스 확인 | api-conventions.md |
| Q20 | BlockHound 적용 범위 (테스트에서만 검출되는 블로킹, 서드파티 허용 목록). 12/18 P2-3: 모든 테스트에 자동 설치, 허용 목록 없음 (기존 테스트 전체 검출 0건, 확인됨(실행)). 12/25 P4-1: 리눅스의 난수 읽기 메서드 1개만 예외로 둠 (ADR-002). 남음: 테스트가 지나지 않는 경로의 블로킹은 못 잡음, 새 라이브러리(Redis 등)가 들어올 때 다시 봄 | 블로킹 금지 검증 한계 | 새 의존 추가 작업 | ADR-001 (ADR1-002) |
| Q21 | (해결 2026-12-22 ADR-029) 게이트웨이 JWT 서명 키 위치 = 기존 common·auth처럼 설정 파일에 값 (확인됨(소스): 두 모듈 모두 모든 프로필 `application*.properties`에 직접 기록, helm에 JWT용 env·Secret 칸 없음). 키는 `application-<프로필>.properties`에 직접(`jwt.common.secret`), 그 파일들을 Git에서 제외 | — | — | repository-overview.md, auth.md, ADR-029 |
| Q22 | `detail-all`에서 역할이 없는 사용자(`role` null)의 실제 응답 | 사용자 조회 실패 처리 | 로컬 재현 또는 담당 확인 | auth.md |
| Q23 | `risk_management_query`·`portfolio_query`의 Slice 조회기 중 keyset 꼴이 아닌 6개의 방식 | `scroll` 관례 일반화 범위 | 해당 파일 확인 | api-conventions.md |
| Q24 | (해결 2026-12-14 ADR-010) 관리 API 호출 권한 = `role_type_code` `01` + 취소·비활성 아님, 관리 화면 세션 또는 common Bearer만, 호출마다 `detail-all` 재확인. 조사 결과 common 역할·메뉴 관리 API는 서버 권한 검사 없음 | 관리 API 인가 설계 | — | admin-ui.md |
| Q25 | (해결 2026-12-28) starter와 같은 이름의 애너테이션 `@QueryString`과 WebFlux용 리졸버를 게이트웨이에 만듦 (`web/QueryStringArgumentResolver`). 이전 질문: WebFlux에서 GET 질의(snake_case 키)를 DTO(camelCase 칸)로 받는 방식 — 기존은 starter `@QueryString`(MVC 리졸버) | 관리 API scroll 요청 DTO | — | code-conventions.md 3.1 |
| Q26 | (해결 2026-12-23 ADR-033) SDK는 게이트웨이에서 토큰을 응답 본문으로 받음 → 로그인 중계와 쿠키 처리 불필요. 이전 질문: Python SDK가 common 로그인 API에 직접 닿는지(A) 게이트웨이 중계가 필요한지(B), SDK가 로그인 응답 `test_token` 쿠키에서 토큰을 꺼내 Bearer로 보낼 수 있는지, 개발 서버 접속이 HTTP인지 HTTPS인지 | 로그인 중계 여부, `Secure` 쿠키 처리 | Python SDK 담당자 확인 | auth.md, ADR-033 |
| Q27 | 같은 연결로 온 다음 요청을 게이트웨이가 읽지 않고 멈추는 것의 대응. 원인 = reactor-netty 1.2.18의 결함(reactor-netty 이슈 4361, 1.3.8에서 고쳐짐. 1.2 계열은 1.2.18이 마지막이고 고친 버전이 없음, 12/26 Maven 저장소와 이슈로 확인). 앞 요청이 정리되기 전에 온 요청에 게이트웨이가 바로 답하면 생김. 12/26 로컬에서 코어 2개일 때 재현됨 (`AccessLogTest`의 같은 연결로 되풀이하는 요청, reactor-netty만 쓴 코드에서도 재현). 개발 서버는 미확인. 후보: 응답마다 연결을 닫는 설정(`server.netty.max-keep-alive-requests=1`, 같은 테스트를 2번 돌려 모두 멈추지 않음. 그때 정상 응답 300건 중 15~17건이 접근 로그에 `end=cancel`로 남던 것은 P5-3에서 고침, ADR-022), 고친 버전을 쓰는 Spring Boot로 올림. 1/2에 하위 서비스를 거치는 요청을 한 연결에 겹쳐 보낸 테스트에서는 멈추지 않았지만, 바로 답하는 요청은 보내지 않아 해결로 보지 않음 | 연결을 다시 쓰는 SDK와 앞단 ingress의 요청이 시간 초과가 될 수 있음 | 사용자 결정 (접근 로그 오판과 나눠 따로 정함) | ADR-022 |
