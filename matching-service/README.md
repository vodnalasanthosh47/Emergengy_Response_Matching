# Matching Service

Pairs emergency requests with supply (plan items M1–M10). Spring Boot 4, Java 21. A RabbitMQ
worker with no HTTP API beyond health probes: it consumes `matching.requests`, reads and writes
records only through the Coordinator, and publishes retries and notifications back to RabbitMQ.
Stateless, so any number of replicas can consume the queue (KEDA scales them on queue length).

## Layout

```
src/main/java/com/spe/matching/
  MatchingServiceApplication.java
  config/            typed settings (AppProperties), Coordinator RestClient, Clock, correlation ID names
  messaging/         MatchingListener (manual ack), MatchingConsumer (M2: ack / retry / park),
                     RetryRouter (M10), MessagePublisher (publisher confirms), queue names,
                     local-only topology declarations
  services/          MatchingService (M3, the saga), ReservationService (C8: reserve / release),
                     NoMatchService (M8: compensate, retry wider, or UNFULFILLED),
                     MatchNotifier (M9: who is told what), EventService (C6 notify)
  services/matching/ MatchingAlgorithm   ← the algorithm: ranking, allocation, volunteer choice (pure)
                     CandidateSearch     (storage queries with the basic filters)
                     MatchPlanner        (search + algorithm → MatchPlan, by fulfilment mode)
  services/domain/   Geohash (cells and search rings), Distance, MatchSchedule, Otp, Keys, Numbers, Times
  repository/        StorageRepository, CoordinatorApi, IndexBuilder (same as the other services)
  models/            request, slim resource/volunteer views, the queue message, enums
  exceptions/        NotFound, AlreadyExists, Unavailable, ReservationConflict
src/test/java/...    flow tests against a fake Coordinator and a recording broker; algorithm unit tests
```

## How a request is matched

For each `request.created` message (from the Request Service, or back from a retry queue):

1. **Read the request.** Only `PENDING` (new attempt) or `MATCHING` (resume a crashed attempt)
   continue; anything else is a duplicate or out of date and is acked and dropped.
2. **Search** (`CandidateSearch`) with the basic filters, inside a ring of geo cells around the user.
   Each try widens it one ring at a time (3×3 → 5×5 → 7×7 → 9×9 cells, ≈15 → 45 km, up to
   `MAX_SEARCH_RING`) and stops at the first ring where a whole plan fits, so near help wins and far
   help is still found at once:
   - resources: right type, `AVAILABLE`, stock left. Mobile ones (trucks) also count from one ring further out;
   - volunteers: `AVAILABLE`, near the first pickup (delivery) or the user (transport), enough
     capacity (delivery) or seats (transport).
3. **Decide** (`MatchingAlgorithm`):
   - DELIVERY: nearest stock first until the quantity is covered, at most 3 pickups; the volunteer
     closest to the first pickup who can carry `quantity × load per unit` kg;
   - DIRECT (shelter): the nearest single shelter with enough beds for the whole party, no volunteer;
   - SERVICE (transport): the closest idle driver with enough seats, who takes on their whole capacity;
   - volunteers who rejected this request, or whose last GPS report is older than 15 min, are skipped.
4. **Record the plan** on the request (`MATCHING`, with a pickup OTP for deliveries), so a crash
   resumes the same plan instead of reserving a different one.
5. **Reserve** stock and capacity, one version-checked write per record. Each leaves a marker
   (`reservations[request_id]`, `active_request_ids`), so repeating a step changes nothing.
6. **Mark `MATCHED` and notify** through `notification.exchange`: the volunteer gets the task (with
   the pickup OTP), each organisation its pickups (without it), the user who is coming.

**Nothing found, or a reservation lost to someone faster:** whatever was reserved is given back,
`matchAttempts` goes up, and the request waits in `matching.retry.30s` / `.2m` / `.5m` (by attempt
count) before coming back, in case new stock or volunteers have appeared. The user hears
`UNFULFILLED` after 2 hours of searching.

**New supply cuts the wait short** (`SupplyWatch`). Every `SUPPLY_WATCH_INTERVAL` (5 s) each
replica asks storage which stock and volunteers changed since its last look (registered,
reactivated, moved, restocked, back on duty, capacity freed: every write bumps `updatedAt`) and
re-queues each `PENDING` request that could use them: within search reach, and for stock the same
type and medicine. A request is re-queued early at most once per `SUPPLY_WATCH_COOLDOWN` (15 s),
decided by a version-checked write of `sweptAt`, so several replicas never double it. An early try
that fails again sends no second retry message (`retryDueAt` says one is already on its way), so
messages never multiply. Cost: three indexed queries a pass, or one when nothing is waiting.

**After the match** the Request Service takes over: accept, reject (it releases the reservations and
republishes, and matching then skips that volunteer), pickups, delivery.

**Message errors:** storage or broker trouble sends the message to `matching.retry.30s` without
counting it; any other failure counts in the `x-errors` header, and the 5th parks the message in
`matching.dead`. Unreadable messages go to `matching.dead` at once. A message is acked only after it
has been handed on; if even that fails, it is nacked and the broker redelivers it.

## Configuration

| Variable | Default |
|---|---|
| `PORT` | `8084` (health probes only) |
| `COORDINATOR_URL` / `INTERNAL_TOKEN` / `COORDINATOR_TIMEOUT` | `http://localhost:8080` / `dev-token` / `5s` |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` / `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `localhost` / `5672` / `guest` / `guest` |
| `PREFETCH` / `CONSUMERS` | `10` / `4` (unacked messages per consumer; consumer threads per replica) |
| `DECLARE_TOPOLOGY` | `false`; `true` creates the exchanges and queues for local runs without the broker definitions |
| `PUBLISH_CONFIRM_TIMEOUT` / `MAX_MESSAGE_ERRORS` | `2s` / `5` |
| `MATCH_WINDOW` / `LOCATION_STALE` / `MAX_ALLOCATIONS` / `OTP_LENGTH` | `2h` / `15m` / `3` / `6` |
| `CAS_RETRIES` / `RETRY_BACKOFF` / `QUERY_LIMIT` | `5` / `100ms` / `200` (per shard) |

Readiness (`/actuator/health/readiness`) includes RabbitMQ: without a broker the worker has nothing
to do. Liveness does not, so a broker outage never restarts the pods; the consumers reconnect by
themselves.

## Run

```bash
DECLARE_TOPOLOGY=true mvn spring-boot:run
curl localhost:8084/actuator/health
```

Needs RabbitMQ and a running Coordinator (with storage nodes) to match anything.

## Test

```bash
mvn test
```
