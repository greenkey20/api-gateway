# API·코딩 관례

- 비교 대상: `common`·`common_query`·`rule`·`rule_query`·`risk_management`·`bond_market_making_order` (6개). 그 밖은 전수 확인 안 함

## 1. 계층 흐름 (VERIFIED-SRC)

- 예: `common/src/main/java/com/tradegene/common/commandservice/infrastructure/adapter/web/MenuController.java` 22~63
  - `@PostMapping("/register")` → `_setRegisterUseCaseInput(MenuRegisterRequest)` → `menuUseCase.register()` → `MenuRegisterUseCaseOutput` → `_set…Response()` → `new ResponseEntity<>(ApiResponse.success(…), HttpStatus.OK)` (36행)
- 패키지 뼈대 (루트 `CLAUDE.md` 12절)
  - `<module>/commandservice/{application/{dto,service,ports/{in,out}}, domain/{code,dto,model,service}, infrastructure/{config,adapter/{web,proxy,database,messaging/{in,out},dto}}}`
  - 조회 모듈은 `queryservice`
  - WebFlux 모듈 `algorithm_matching_engine`도 같은 뼈대 사용. `exture`는 자체 구조
- 이름: `XxxRequest`/`XxxResponse` (adapter dto), `XxxUseCaseInput/Output`, `XxxDomainServiceInput/Output`, `XxxReader`/`XxxStore` (ports/out)
- 변환 메서드는 `_set…`으로 시작하는 private 메서드

## 2. 엔드포인트 (VERIFIED-SRC, 전 모듈 `@*Mapping` 집계)

- POST 488 / GET 737, PUT·DELETE·PATCH 0
- 마지막 경로 빈도 (`@Post/GetMapping("…")` 문자열의 마지막 `/` 뒤 부분 집계): `{id}` 83 · `scroll` 71 · `register` 64 · `modify` 43 · `cancel` 36 · `inquiry` 27 · `detail` 18 · `count` 18 · `{issueCode}` 17
- 형식: `POST /api/<자원>/register·modify·cancel` (`@RequestBody`), `GET /api/<자원>/scroll`·`detail…` (`@QueryString` 또는 `@RequestParam`)
- 취소 = 논리 삭제: `cancel_yn`
  - 조회 조건 `…AndCancelYn(Code.NO)` (`common` `MenuDomainService.java` 43·84·144)

## 3. DTO·JSON (VERIFIED-SRC)

- 성공 DTO는 클래스마다 `@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)`
  - 파일 수: common 136 · common_query 79 · risk_management 64 · rule 50 · rule_query 37 · bond_market_making_order 23
- 질의 문자열 → DTO: starter `QueryStringArgumentResolver` + `@QueryString` (예 `common_query` `UserController.detailAll` 58행)
- 오류 본문만 camelCase (http-trace.md 2절)
- 페이징: starter `base/ScrollRequestDto`(`page_size`)·`ScrollPagingResponseDto`(`total_elements`·`has_next`)·`PagingRequestDto`(`page_number`·`page_size`)·`PagingResponseDto`
- 화면이 받는 페이징 형식: `KeysetInfo`(`total_elements`, `has_next`, `total_count?`, `next_key?`) (`tradegene-desktop/web/src/api/common/types.ts` 8~13)
- `scroll` = keyset 방식 (VERIFIED-SRC, `common_query/…/infrastructure/adapter/database/UserQueryReaderImpl.java` 29~70·106~108)
  - 요청에 마지막 키 (`UserScrollRequest.lastUserId` → `last_user_id`), 조건 `user.userId.gt(lastUserId)`(`_nextKey`), 정렬 `userId.asc()`
  - `limit(page_size + 1)`로 1건 더 읽어 `has_next` 판정 → `SliceImpl` 반환
  - 기본 조건 `cancel_yn = N` + 선택 조건 (값이 비면 조건 없음)
  - 사용 범위: `_nextKey`·`gt(…getLast…)` 꼴 파일 = common_query 11 · rule_query 5 · risk_management_query 3 · portfolio_query 1, `.offset(` 0건 (4개 모듈 확인). Slice 조회기 중 risk_management_query 3·portfolio_query 3은 이 꼴에 안 잡혀 방식 UNCONFIRMED

## 4. 입력 검증·트랜잭션 (VERIFIED-SRC)

- `@Valid`·`@Validated` 0건 (6개 모듈)
- 검증은 DomainService의 `_check…Input()`에서 `DomainException(ErrorInfo.ERROR_0001 …)`
- `@Transactional`은 application service에 집중 (common 17 파일 / domain 1)
  - 조회는 `readOnly = true` (예 `common_query` `UserService.detailAll` 52행)
- 예외: common `domain/service/UserDomainService.java`의 메서드 3개에 `@Transactional(propagation = REQUIRES_NEW, noRollbackFor = DomainException.class)` (565·675·763행, 763 = `logout`) → 로그인 실패 기록을 남기려는 용도로 보임 (INFERRED)
- 예외: `bond_algorithm` 주문 경로 트랜잭션 예외 (그 모듈 `CLAUDE.md`)

## 5. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| `register/modify/cancel/scroll` 경로·`cancel_yn` | REUSE | 관리 API, 이후 화면 편입 비용 최소. 앞의 셋은 `ApiController`에 구현됨 (규격 = `guide/api.md` "관리 API"), `scroll`은 P4-3 |
| snake_case 성공 DTO | REUSE | 화면 기대 형식 |
| 계층·이름 규칙 | ADAPT | reactive 반환형 (`Mono`/`Flux`) |
| DomainService 수동 검증 | REUSE | `ApiDomainService`의 `_check…Input`. Bean Validation은 쓰지 않음 |
| `@Transactional` 위치와 방식 | REUSE | application service 메서드에 붙임. `Mono`를 돌려주는 메서드에서도 됨 (VERIFIED-RUN, `ApiTransactionTest`, PAT-014) |
