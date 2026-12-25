# ADR-004 공통 라이브러리(tradegene-starter) 사용 안 함

| 항목 | 내용 |
|---|---|
| 상태 | 채택 |
| 결정일 | 2026-12-11 (노션 작업 일지 "결정 기록"). 같은 날 사후 기록 |
| 결정자 | 사용자 |
| 관련 | ADR-001, 모듈 `CLAUDE.md` 4절·5절, ai-context PAT-001·002·004·007·009·025, open-questions Q15 |

## 1. 배경 (Context)

- 저장소 표준 모듈은 starter를 쓰고, starter가 헤더 읽기·`trace_id`·공통 응답 형식·오류 처리·로그 형식·Kafka 헤더 전파를 자동으로 끼워 넣음
- 게이트웨이는 WebFlux (ADR-001)

## 2. 결정 요인 (Decision Drivers)

- 기존 시스템 호환성: starter가 맞춰 주던 약속을 지켜야 함
- 기술 적합성: starter 빈이 WebFlux에서 동작하는지
- 영향 범위: starter 변경 = 전체 재배포
- 보안: 신원 헤더 처리를 게이트웨이가 새로 정해야 함

## 3. 대안 (Alternatives)

### A. starter 그대로 사용

- 장점: 약속을 자동으로 맞춤
- 단점: MVC 전용 빈(`WebInterceptor`·`ForwardedHeaderFilter`), `ExceptionAutoConfiguration`이 조건 없이 `KafkaProducerUtil`을 요구 → Kafka 연결 필수, JPA·Feign 자동 설정도 함께 들어옴 (확인됨(소스), PAT-025). WebFlux에서 기동 실패 가능 (가정, Q15)

### B. starter를 고쳐 WebFlux 지원

- 장점: 약속의 원본이 한 곳
- 단점: starter 커밋 = 전체 MSA 재배포 (다른 팀 포함). 사용자 명시 지시 없이 고치지 않는 공통 모듈

### C. starter를 쓰지 않고 약속만 직접 맞춤 (선택)

- 장점: 기존 모듈 영향 0, 필요한 것만 구현
- 단점: 약속이 바뀌면 게이트웨이도 따로 고쳐야 함 (중복 구현)

## 4. 결정 (Decision)

- 게이트웨이는 starter 의존을 두지 않음
- 직접 맞출 약속 (모듈 `CLAUDE.md` 4절): 헤더 이름 5개(snake_case)·숫자 헤더, 공통 응답 형식 `{status, content}`, 오류 칸 camelCase, 성공 칸 snake_case, CORS, 로그 한 줄 형식, 지표·헬스 경로
- 오류 코드는 게이트웨이 전용 체계 (starter `ErrorInfo`에 추가하지 않음)

## 5. 결과 (Consequences)

### 좋은 점 (Positive)

- 다른 팀 재배포·Kafka 의존 없음
- 신원 헤더를 게이트웨이 규칙(ADR-005)대로 처리 가능

### 감수할 것 (Negative)

- 약속 7가지를 직접 구현·테스트 (SKEL-005~007, TRACE)
- starter 쪽 약속이 바뀌어도 자동으로 따라가지 않음

### 남은 위험 (Risks)

- 약속 어긋남이 하위 서비스에서야 드러날 수 있음 → 4절 약속을 테스트로 고정 (SKEL·TRACE·AUTH-009·019)

## 6. 검증 (Verification)

| ID | 조건 | 기대 결과 | 실제 결과 |
|---|---|---|---|
| ADR4-001 | 의존성 목록 | starter 없음 | 확인됨(실행) 12/15 `./gradlew --offline -q dependencies --configuration runtimeClasspath`에서 `tradegene`·servlet·webmvc 0건 (tomcat은 EL 라이브러리 `tomcat-embed-el`만), ArchUnit "다른 tradegene 모듈 의존 금지" 통과 |
| ADR4-002 | 게이트웨이 오류 응답 형식 | 기존 공통 응답 형식·오류 칸과 같음 | 미확인 (#7 SKEL-005) |
| ADR4-003 | 하위 서비스가 받는 헤더 | 이름·형식이 기존과 같음 | 통과 (로컬 12/24 `CommonJwtAuthenticationTest`, `TraceIdTest`) |

## 7. 다시 검토할 조건

- starter가 MVC 전용 부분과 공통 계약 부분으로 나뉠 때

## 8. 참고 (References)

- ai-context `http-trace.md` 3절, `patterns.md` PAT-025
- 루트 `CLAUDE.md` 1절 (공통 모듈 커밋 = 재배포)
