# 여러 인스턴스의 목록 맞추기 (Redis Pub/Sub, 주기적 재적재)

## 1. 정의 (Definition)

- 인스턴스마다 메모리에 둔 같은 목록을, 원천(DB)이 바뀔 때 함께 바꾸는 것
- Redis Pub/Sub: 채널에 보낸 메시지를 그때 구독하고 있는 쪽 모두에게 전하는 기능. 저장하지 않으므로 받지 못한 메시지는 다시 오지 않음
- 출처: Redis 문서 "Redis Pub/Sub" (https://redis.io/docs/latest/develop/pubsub/)

## 2. 왜 생겼나 (Why It Exists)

- 요청마다 DB를 읽으면 느리고 DB가 멈추면 전달도 멈춤 → 목록을 메모리에 둠
- 메모리에 두면 한 대에서 바꾼 것을 다른 대가 모름 → 알리는 방법이 필요함

## 3. 작동 원리 (How It Works)

- 신호에는 "바뀌었음"만 있고 바뀐 내용은 없음. 받은 쪽이 DB를 다시 읽음 → 신호의 순서가 바뀌거나 겹쳐도 결과가 같음
- 신호는 DB를 커밋한 뒤에 보냄. 먼저 보내면 받은 쪽이 바뀌기 전의 값을 읽을 수 있음
- 신호를 놓칠 수 있으므로 30초마다 다시 읽음. 신호는 빠르게 하는 역할이고, 맞추는 것을 보장하는 쪽은 주기임

## 4. 이 프로젝트 적용 (Tradegene Application)

- 결정과 시간 값 = ADR-040
- 적재는 한 번에 하나씩 함. 적재 중에 여러 번 불러도 기다리는 적재는 1개로 합침. 기다리는 적재는 아직 DB를 읽지 않았으므로 그 사이의 변경도 읽음

## 5. 관련 코드 (Related Code)

| 하는 일 | 코드 | 테스트 |
|---|---|---|
| 신호를 보낸 뒤 자기 목록 적재 | `RouteService.reloadAll()` | `RouteSignalTest` |
| 하나씩 적재, 기다리는 적재 합치기, 전체 제한 시간 | `RouteService.reload()` | `RouteServiceTest`, `DatabaseRouteTest` |
| 발행 | `RouteProducerImpl` | `RouteProducerImplTest` |
| 구독, 다시 구독될 때 적재 | `RouteConsumer` | `RouteConsumerTest` |
| 30초마다 적재 | `RouteSchedulerImpl` | `RouteSyncTest` |
| 끊긴 동안의 명령을 바로 실패시킴 | `RedisConfig` | `RedisConnectionTest` |

## 6. 대안 (Alternatives)

| 방법 | 장점 | 단점 |
|---|---|---|
| 신호에 바뀐 내용을 담음 | DB를 다시 읽지 않음 | 하나를 놓치거나 순서가 바뀌면 계속 어긋남 |
| Kafka | 받지 못한 메시지를 나중에 받음 | 인스턴스마다 받으려면 구독 그룹을 따로 둬야 함. 게이트웨이는 Kafka를 쓰지 않음 |
| 주기만 둠 | 가장 단순함 | 평소에도 주기만큼 늦음 |

## 7. 실패 시나리오 (Failure Scenarios)

| 상황 | 증상 | 대응 |
|---|---|---|
| Redis가 꺼짐 | 발행이 바로 실패함 | 관리 API는 200, WARN 1줄. 다른 인스턴스는 주기로 반영. Redis가 돌아오면 다시 구독되고 1번 적재함 |
| Redis가 연결은 둔 채 응답하지 않음 | 발행이 약 0.6초 뒤 실패함 | 위와 같음. 연결이 끊기지 않아 다시 구독되지 않으므로 놓친 변경은 주기가 맞춤 |
| 기동할 때 Redis가 없음 | 구독 실패 | 게이트웨이는 뜨고 5초마다 다시 구독함 |
| 구독용 컨테이너가 첫 접속에 실패함 | 그 컨테이너는 Redis가 돌아와도 계속 실패함 | 시도할 때마다 새로 만들고 닫음 |
| Redis의 첫 명령을 이벤트 루프에서 부름 | 접속할 때까지 스레드를 붙잡아 BlockHound가 검출함 | `boundedElastic`에서 시작함 |
| DB가 응답하지 않음 | 적재 실패가 되풀이됨 | 이전 목록으로 전달함. 연결은 5개를 넘지 않음 |
| 답 없는 접속이 연결 5자리를 모두 차지함 | DB가 돌아와도 그 인스턴스의 재적재가 회복하지 못하는 경우가 있음 | 해결되지 않은 제약. 그 파드만 다시 시작함 (`guide/runbook.md` 6-2절) |

## 8. 면접 설명 (Interview Explanation)

- "설정을 메모리에 두고, 변경은 Redis Pub/Sub으로 알리되 신호는 유실될 수 있다고 보고 주기적으로 DB를 다시 읽게 했음. 신호에는 내용을 담지 않아 순서와 중복을 신경 쓰지 않아도 되고, 반영이 늦어지는 시간에 상한이 있음"

## 9. 관련 용어 (Related Terms)

- Redis Pub/Sub, Policy Cache, Last-known-good Snapshot, keepalive → `docs/glossary.md`
