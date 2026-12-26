# api-gateway AI 참고 문서 (ai-context)

- 목적: 독립 모듈 `api_gateway`(배포 이름 `api-gateway`, 경로 `/app/api-gateway`)를 개발할 때 참고할 기존 `tradegene_woori` 구현 사실을 모음
- 작성: 2026-12-11, 소스 읽기 분석 결과 (애플리케이션 소스·설정 수정 없음)
- 위치: `api_gateway/docs/ai-context/` — `docs/`는 `svn:ignore`(SVN 커밋·재배포 없음), 이 폴더는 `.gitignore`(회사 소스 분석이라 개인 GitHub에도 올리지 않음)
- 비밀 값·토큰·IP·고객 정보는 적지 않음

## 1. 표기 (근거 등급)

| 표기 | 뜻 | 증거 수준 |
|---|---|---|
| VERIFIED-SRC | 소스·설정을 직접 읽어 확인 | 높음 (정적, 실행 동작은 아님) |
| VERIFIED-RUN | 이 분석에서 직접 실행·서버 호출로 확인 | 높음 (그 환경·시점 한정) |
| REPORTED | 사용자 실행 결과·담당자 설명·문서로만 확인, 직접 재현 안 함 | 중간 (출처를 함께 적음) |
| INFERRED | 여러 근거로 미루어 봄 | 낮음 |
| UNCONFIRMED | 추가 확인 필요 | — |
| [제안] | 게이트웨이 설계안. 기존 관례가 아님 | — |

- 등급은 올려 적지 않음: REPORTED를 VERIFIED로 옮기려면 직접 소스·실행으로 다시 확인
- 한 사실에 근거가 둘이면 둘 다 적음 (예 `VERIFIED-SRC + REPORTED(12/11 사용자 PowerShell)`)
- 줄 번호는 2026-12-11 작업본 기준. 소스가 바뀌면 어긋날 수 있음

## 2. 문서 목록

| 문서 | 내용 |
|---|---|
| [repository-overview.md](repository-overview.md) | 저장소 구조, 빌드, 모듈 의존, 실행·배포 |
| [patterns.md](patterns.md) | 패턴 카드 `PAT-###` (사실·근거·예시·적용·이유) — 이슈·커밋·리뷰에서 이 ID로 가리킴 |
| [auth.md](auth.md) | JWT 발급·검증, 쿠키, 사용자 조회, 모듈 간 차이 |
| [http-trace.md](http-trace.md) | 요청 헤더, `WorkContext`, `trace_id` 전파, 오류 처리 |
| [api-conventions.md](api-conventions.md) | 컨트롤러~저장소 흐름, 엔드포인트·DTO·검증·트랜잭션 |
| [code-conventions.md](code-conventions.md) | Java 작성 관례: 계층별 클래스 모양·lombok·이름·logger·주석, ArchUnit 강제 범위 |
| [persistence.md](persistence.md) | PostgreSQL·JPA·등록/수정 기록 칸·DDL 관리 |
| [redis.md](redis.md) | Redis 설정·키·TTL·Pub/Sub 유무 |
| [kafka.md](kafka.md) | Kafka 설정·토픽·헤더 (게이트웨이 미사용, 참고용) |
| [monitoring.md](monitoring.md) | 로그 형식·레벨·지표·헬스 |
| [admin-ui.md](admin-ui.md) | Thymeleaf 내장 화면 선례 |
| [open-questions.md](open-questions.md) | 미해결 질문·확인 필요 항목 |

- 기준 문서는 이 폴더
- 모듈 규약: `../../CLAUDE.md`

## 3. AI 사용 규칙

- 기능을 구현하기 전에 관련 주제 문서를 먼저 읽음
- 문서에 적힌 클래스·메서드·줄이 지금 소스에 그대로 있는지 확인한 뒤 씀
- 문서와 소스가 다르면 소스가 기준. 다른 점을 보고하고 문서 갱신을 제안
- 기존 패턴을 그대로 따르고, WebFlux 때문에 안 되는 것만 다르게 씀. 다른 이유의 예외는 구현 전에 사용자 승인을 받음 (ADR-018)
- 필요한 패턴이 없으면 구현 전에 보고
- 작성 방식의 참고 기준 = 하나은행과 산업은행 저장소가 먼저, 그다음이 `tradegene_woori`에서 참고 기준에 맞는 줄. 근거는 `.claude/scripts/check-references.py`로 확인
- 근거에는 "몇 개 중 몇 개"를 적음. 한 모듈의 구현을 저장소 전체 관례로 일반화하지 않음 (문서에 "사용 범위"를 적어 둠)
- 기존 starter·다른 MSA를 바꾸는 것을 해결책으로 가정하지 않음
