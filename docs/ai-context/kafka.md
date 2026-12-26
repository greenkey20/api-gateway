# Kafka (참고용)

- [결정됨, `api_gateway/CLAUDE.md`] 게이트웨이는 Kafka를 쓰지 않음 (접근 로그 = 표준 출력 → Loki, 정책 동기화 = Redis). 이 문서는 `trace_id`를 하위에서 이어 볼 때만 참고

## 1. 설정 (VERIFIED-SRC)

- `tradegene-starter/src/main/java/com/tradegene/autoconfigure/KafkaAutoConfiguration.java`
  - Producer: String/String 직렬화(52~53·67~68), `TRANSACTIONAL_ID` = UUID(54·69), 인터셉터(55·70) = `KafkaProducerInterceptor`
  - Consumer: String/String(155~156), `AUTO_OFFSET_RESET` 설정 값(157), 인터셉터(161) = `KafkaConsumerInterceptor`
  - `customErrorHandler`(138~150): 아무것도 하지 않고 `null` 반환 → 리스너 오류를 삼킴
- 접속 = `kafka.bootstrap-servers` (환경 변수 `KAFKA_SERVERS`)

## 2. 이름 (VERIFIED-SRC, 문자열 집계)

- 토픽 `<도메인>.<동작>.main` 268건 (예 `algo.heartbeat.main`, `algorithm-account-declaration.register.main`)
- 시뮬레이터 체인은 `algorithm-simulator-` 접두 (루트 `CLAUDE.md` 7절)
- groupId = 대부분 모듈 이름 (`krx-bond-interface` 46, `data-management` 19, `risk-management` 14, `websocket` 13, `bond-algorithm` 12 …)
  - 예외: bond_algorithm `signal` 2·`bond-scheduler` 1, websocket `websocket-exec-state` 1
- 리스너가 많은 모듈 (`@KafkaListener` 있는 파일 수 / 어노테이션 수): bond_algorithm 13 / 21 · risk_management 7 / 14 · krx_bond_interface 7 / 46

## 3. trace_id

- 메시지 헤더 camelCase `traceId` 등 (http-trace.md 1절)
- HTTP 헤더 `trace_id`와 이름이 다름 → Loki 검색 시 같은 UUID 값으로 이어짐

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| Kafka 전체 | 해당 없음 | 게이트웨이 미사용 |
| 헤더 이름 차이 | 참고 | 추적 검증 시나리오에서 Kafka 이후 구간 확인 |
| 오류 삼킴 처리기 | AVOID | 참고로만 |
