# 관리 화면 (서버 렌더링)

- 선례: WebFlux + Thymeleaf 2개 (`algorithm_matching_engine`·`exture`). 둘 다 회사 원본 화면을 복사한 계열 (매칭엔진 = exture 복사)

## 1. 구조 (VERIFIED-SRC, `algorithm_matching_engine`)

- `src/main/java/com/tradegene/algorithm_matching_engine/commandservice/infrastructure/adapter/web/MyPageRouter.java` 23~ (매핑마다 7줄 간격)
  - `@Controller`, `@RequestMapping("/")`(23) → `"index"`, `/market/order`(28) → `"market/order"`, `/market/order-detail`·`order-monitor`·`replay`·`instrument` … 템플릿 이름 반환
- 템플릿: `src/main/resources/templates/index.html`, `admin/{batch,channel}.html`, `market/{instrument,order,order-detail,order-monitor,replay}.html`, `fragments/…`
- `exture`도 같은 템플릿 구조, 컨트롤러는 `exture/zzz/MyPageRouter.java`

## 2. 경로 앞부분 처리 (VERIFIED-SRC)

- 앞단 HTTPRoute가 `/app/<이름>`을 떼고 `X-Forwarded-Prefix` 추가 (repository-overview.md 5절)
- `server.forward-headers-strategy=framework`: 하나은행 저장소 `eugene_derivative_interface`의 `application-kprod.properties` 26행. 매칭엔진 `src/main/resources/application.properties` 7행도 같음 (소스 주석: context path는 `X-Forwarded-Prefix`를 옮긴 값)
- 템플릿 링크 `th:href="@{/admin/batch}"` 형식 → 앞부분 경로가 자동으로 붙음
- 화면 JS는 `${baseUrl}`를 붙여 `fetch` (예 `market/replay.html`)

## 3. 화면 인증 (VERIFIED-SRC)

- 두 모듈 모두 Spring Security 의존 없음, 화면 로그인·권한 코드 없음
- "Session" 검색 결과는 TCP 채널 세션으로, 화면 세션이 아님

## 4. 관리 API 형식

- 게이트웨이가 따를 형식 = api-conventions.md 2절 (`common` 기준 `register/modify/cancel/scroll` + `ApiResponse`)
- exture의 화면용 관리 API는 다른 방식임 (VERIFIED-SRC, `exture/src/main/java/com/tradegene/exture/`)
  - `channel/external/ChannelController.java` 19~63: `@RequestMapping("/api/channels")`, REST 경로 변수 (`/members/{memberKey}/servers/{serverKey}/start·stop·disconnect`, `GET …/status`), 반환 `Mono<ChannelInstance>` (`ApiResponse` 없음), 작업은 `Mono.fromCallable` + `Mono.fromFuture`
  - 배치 화면의 API (참고 대상이 아님): `@RequestMapping("/batch")`, `GET /schedules`·`POST /job/run|pause|resume/{group}/{name}`·`POST /trigger/update/…`, 반환 `List<Map<String, Object>>`를 동기로 만듦 (Quartz `SchedulerException`, 이벤트 루프에서 블로킹 가능 — INFERRED)
  - 두 컨트롤러 모두 인증·권한 없음

## 5. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| `@Controller` + 템플릿 이름 반환 + `templates/` 구조 | REUSE | 같은 스택 선례 |
| `forward-headers-strategy=framework` + `@{}` 링크 | REUSE | `/app/api-gateway` 아래에서 링크 유지 |
| 화면 인증 없음 | AVOID | 게이트웨이 관리 화면은 정책을 바꾸므로 자체 로그인 필요 [제안] (auth.md 4절) |
| 화면이 관리 API(JSON)를 부르는 방식 | ADAPT | 관리 API를 먼저 만들고 화면은 그 위에 [제안] |
| exture 관리 API 형식 (경로 변수·`ApiResponse` 없음·동기 생성·인증 없음) | AVOID | 저장소 관리 API 관례(common)와 다르고, 이벤트 루프 블로킹·인증 부재 |
