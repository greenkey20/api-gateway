# Redis

## 1. 설정 (VERIFIED-SRC)

- `tradegene-starter/src/main/java/com/tradegene/autoconfigure/RedisAutoConfiguration.java` 15~40
  - `@ConditionalOnClass(RedisTemplate.class)`
  - `RedisTemplate<String, Object>`
  - 키·해시 키 = `StringRedisSerializer`
  - 값·해시 값 = `GenericJackson2JsonRedisSerializer` (ObjectMapper + `JavaTimeModule`, `WRITE_DATES_AS_TIMESTAMPS` 끔 → ISO 날짜)
- 접속 = `spring.data.redis.host` (환경 변수 `REDIS_HOST`)·`spring.data.redis.port`
- Reactive Redis 사용처 없음

## 2. 키·TTL (VERIFIED-SRC)

- 키 이름 형식 `<종류>:<대상>`. 자주 쓰는 접두: `ind:{…}`·`rule_signal_mm:`·`rule_ar_action_ar:`·`price:`·`krx_market_execution_latest:`·`krx_market_order_latest:` (문자열 상수 집계)
- TTL 지정 확인된 곳
  - 산업은행 저장소 `data_management`의 `KrxMarketExecutionCandleCacheStoreImpl` 23, 29행: 저장한 뒤 `redisTemplate.expire(key, ttl, TimeUnit.SECONDS)`, `expire(key, 7, TimeUnit.HOURS)`
- 그 밖 모듈의 TTL·캐시 무효화 관례는 확인하지 않음 (UNCONFIRMED)

### 저장과 읽기 클래스 (VERIFIED-SRC)

| 구분 | 모양 | 예 |
|---|---|---|
| 읽기 | `Map<String, Object> findBy…Key(String key)` → `redisTemplate.opsForHash().entries(key)` | `bond_market_making_order` `KrxMarketOrderCacheReaderImpl`, common `ProductCacheReaderImpl` |
| 저장 | `void saveHash(String key, Map<String, Object> hashMap)` → `opsForHash().putAll(key, hashMap)`. 목록은 `saveList` → `leftPush` 뒤 `trim` | common `ProductCacheStoreImpl`, data_management `KrxMarketOrderCacheStoreImpl` |
| 위치 | 포트는 `ports/out`, 구현은 `adapter/database`. 키는 도메인 서비스가 `Code.REDIS_…` 상수로 만듦 | `bond_market_making_order` `KrxMarketOrderCacheDomainService` |

- BM과 RM에는 읽기만 있음. 저장은 common, data_management, rule에서 찾음. `…CacheStore` 10개는 모두 Redis
- 게이트웨이의 `RouteCacheStore`는 이름의 모양만 같고 Redis가 아니라 게이트웨이 메모리의 목록임 (ADR-039). 게이트웨이는 Redis를 신호(P4-6)에만 쓰고 값을 저장하지 않음

## 3. Pub/Sub (VERIFIED-SRC)

- 하나은행과 산업은행 저장소에도 Redis 발행과 구독이 0개. `convertAndSend`는 하나은행 6개, 산업은행 7개 파일이고 모두 STOMP
- Redis Pub/Sub (`RedisMessageListenerContainer`·`convertAndSend` on Redis) 사용처 없음
- `websocket`의 `convertAndSend`는 STOMP `SimpMessageSendingOperations` (`MessagePublisherImpl.java` 9·16행)로, Redis가 아님

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| String 키 + JSON 값 직렬화 | ADAPT | reactive 클라이언트로 같은 직렬화 [제안] |
| 키 이름 `<종류>:<대상>` | REUSE | 기존 키와 같은 모양, 게이트웨이 접두 필요 [제안] |
| Pub/Sub 정책 갱신 신호 | 게이트웨이가 처음 만듦 | 모양은 Kafka의 `…Producer`, `…ProducerImpl`, `…Consumer`를 따름 (ADR-040). 30초 주기 재적재를 함께 둠 |
| 오류·재연결 처리 | 게이트웨이가 처음 만듦 | 제한 시간 500ms, 끊긴 동안은 바로 실패 (ADR-040). 산업은행 저장소의 Redis 설정은 주소와 포트뿐 |
