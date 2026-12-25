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
  - `bond_algorithm` `BusinessClockPublisherImpl.java` 37행: 업무 시계 키, `Duration.ofHours(ttlHours)` (starter `BusinessClockAutoConfiguration.publish` 사용)
  - `market_indicator_management` `application.properties` 223~225: `market-indicator-management.redis.sec-key-ttl-…`·`pointer-ttl-…` 설정 (주석: 엔진이 멈추면 5초 뒤 포인터 만료). 저장 코드는 `KrxIndicatorCacheStoreImpl` 등 (상세 미확인)
- 그 밖 모듈의 TTL·캐시 무효화 관례는 확인하지 않음 (UNCONFIRMED)

### 저장과 읽기 클래스 (VERIFIED-SRC)

| 구분 | 모양 | 예 |
|---|---|---|
| 읽기 | `Map<String, Object> findBy…Key(String key)` → `redisTemplate.opsForHash().entries(key)` | `bond_market_making_order` `KrxMarketOrderCacheReaderImpl` (기준 모듈), common `ProductCacheReaderImpl` |
| 저장 | `void saveHash(String key, Map<String, Object> hashMap)` → `opsForHash().putAll(key, hashMap)`. 목록은 `saveList` → `leftPush` 뒤 `trim` | common `ProductCacheStoreImpl`, data_management `KrxMarketOrderCacheStoreImpl` |
| 위치 | 포트는 `ports/out`, 구현은 `adapter/database`. 키는 도메인 서비스가 `Code.REDIS_…` 상수로 만듦 | `bond_market_making_order` `KrxMarketOrderCacheDomainService` |

- 기준 모듈 2개에는 읽기만 있음. 저장은 common, data_management, rule, market_indicator_management, bond_algorithm에서 찾음. `…CacheStore` 10개는 모두 Redis
- 게이트웨이의 `RouteCacheStore`는 이름의 모양만 같고 Redis가 아니라 게이트웨이 메모리의 목록임 (ADR-039). 이 패턴을 따라 쓰는 것은 Redis를 쓰기 시작하는 P4-6부터

## 3. Pub/Sub (VERIFIED-SRC)

- Redis Pub/Sub (`RedisMessageListenerContainer`·`convertAndSend` on Redis) 사용처 없음
- `websocket`의 `convertAndSend`는 STOMP `SimpMessageSendingOperations` (`MessagePublisherImpl.java` 9·16행)로, Redis가 아님

## 4. 게이트웨이 적용

| 항목 | 판정 | 이유 |
|---|---|---|
| String 키 + JSON 값 직렬화 | ADAPT | reactive 클라이언트로 같은 직렬화 [제안] |
| 키 이름 `<종류>:<대상>` | REUSE | 기존 키와 같은 모양, 게이트웨이 접두 필요 [제안] |
| Pub/Sub 정책 갱신 신호 | INVESTIGATE | 저장소 선례 없음 → 게이트웨이가 처음 도입, 신호 누락 대비 주기적 재적재 함께 [제안] |
| 오류·재연결 처리 | INVESTIGATE | 기존 관례 확인 안 함 |
