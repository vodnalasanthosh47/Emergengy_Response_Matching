# Tests

Four levels, from fast and isolated to the whole system under load:

| Level | What | Needs | Run with |
|---|---|---|---|
| Internal (unit + component) | each module on its own | nothing running | `tests/run-tests.sh` |
| Integration | a whole service over HTTP / WebSocket / messages, its neighbours faked | nothing running | `tests/run-tests.sh` |
| System (end-to-end) | every service together through the real APIs | the running app | `local-setup/e2e.mjs`, `tests/k6/run-functional.sh` |
| Load, stress, resilience | the running app under traffic and failures | the running app | `k6 run tests/k6/performance/…` |

`tests/run-tests.sh` runs the first two levels with coverage, which SonarQube reads.
`tests/run-cluster-tests.sh` runs the system level against Kubernetes. Both are pipeline stages.

## Internal tests, per module

### Storage Coordinator (Go, 68 tests, `storage-coordinator-service/tests/`)

Runs the real cluster logic against **fake storage nodes** (`fake_node_test.go`) that can be
silenced, slowed or made to fail.

| File | Covers |
|---|---|
| `membership_test.go` | register (as a pending replica), re-register, heartbeats, the cluster view |
| `election_test.go` | node marked down when silent, election when the primary dies, tie-break on most data, per-shard elections, a restarted primary losing its role, forced elections |
| `write_test.go` | primary then replica, conflicts passed through, 503 without a primary, failover to the replica, fencing off a replica that missed a write, tombstones on delete |
| `read_test.go` | reads go to the primary, fail over to an active replica, key → shard routing (`crc32 mod 3`) |
| `query_test.go` | scatter to every shard, partial results when a shard is down, limits, geohash-pinned queries |
| `sync_test.go` | a rejoining node catches up (or is wiped when stale), broken sync streams |
| `failure_test.go`, `state_file_test.go` | terms survive restarts (state file), a write isn't acknowledged when the state can't be saved |
| `http_test.go`, `metrics_test.go` | HTTP API end to end, internal-token check, Prometheus metrics |

### Storage Node (Go, 30 tests, `storage-node/tests/`)

| File | Covers |
|---|---|
| `router_test.go`, `internal_token_test.go` | routes and methods; the token is checked before routing |
| `data_controller_test.go`, `admin_controller_test.go`, `sync_controller_test.go` | invalid input refused (bad JSON, write modes, terms, sync actions) |
| `query_filter_test.go`, `query_controller_test.go` | the query filter: allowed operators, types, forbidden filters |
| `models_json_test.go`, `config_test.go` | JSON wire format, config from the environment |

### Spring services (JUnit 5)

Each service has the same two kinds of internal test:

- **Unit tests** for pure logic: geohash, quantities, status rules, keys, the matching algorithm.
- **Storage client tests** (`IndexBuilderTest`, `StorageRepositoryTest`): the index fields
  written with each record, and the repository's reads, writes and compare-and-set against a
  fake Coordinator.

| Service | Tests | Unit tests besides storage |
|---|---|---|
| resource-service | 99 | `GeohashTest`, `KeysTest`, `QuantitiesTest`, `StatusRulesTest`, `TokenVersionCacheTest` (signing out old tokens), `SecurityTest` (JWT checks, role-only routes, bcrypt passwords) |
| request-service | 81 | `GeohashTest`, `QuantitiesTest`, `MedicineCatalogueSyncTest` (both services ship the same medicine list) |
| matching-service | 76 | `MatchingAlgorithmTest` (nearest stock first, at most 3 pickups, enough shelter beds, closest fresh volunteer, idle drivers only), `GeohashTest`, `MatchScheduleTest`, `ConsumerTest` (RabbitMQ ack/requeue, retries, dead-lettering after 5 failures) |
| notification-service | 53 | `SubscriptionsTest` (who gets which event) |

### Client (React, vitest, 50 tests, `client/src/**/*.test.ts(x)`)

| Area | Tests |
|---|---|
| Models | `emergencyRequest`, `medicine`, `place`, `resource`, `session`, `task`: parsing API data and display rules |
| API | `http.test.ts`: token and JSON body, readable errors (server internals never shown), session ended on 401 |
| Components | `LocationSearchField`, `PlaceName`, `AddressCard` |
| Screens | `authFlows.test.tsx` (register, login, password reset clicked through), `PastTasksPage`, `router.test.ts` (screen paths never clash with API paths, which the nginx proxy relies on) |

## Integration tests

Each Spring service is started whole (`@SpringBootTest`) and driven through its real API. Its
neighbours are replaced: storage by a **fake Coordinator** (a real HTTP server), RabbitMQ by a
**recording publisher**, and time by a **clock the test moves**, so retries and timeouts run
instantly.

| Service | Base class | Flow tests |
|---|---|---|
| resource-service | `EndToEndTest` (MockMvc) | `AuthFlowTest`, `ProfileFlowTest`, `PasswordResetFlowTest`, `ResourceFlowTest`, `SkeletonTest` |
| request-service | `EndToEndTest` (MockMvc) | `CreateAndViewTest`, `DeliveryFlowTest`, `VolunteerOfferTest`, `HandoverListTest`, `HistoryTest`, `CancelAndRetryTest`, `TransportAndShelterTest`, `ShelterRideTest`, `MaintenanceTest`, `SecurityRulesTest` |
| matching-service | `MatchingFlowTest` (one message at a time) | `DeliveryMatchTest`, `NoMatchAndRecoveryTest`, `SupplyWatchTest`, `ShelterAndTransportTest` |
| notification-service | `LiveTest` (real HTTP + WebSocket) | `EventStreamTest` (SSE), `GpsSocketTest`, `TrackingStreamTest`, `TicketTest`, `PushServiceTest` |

The Go `http_test.go` files play the same role for the Coordinator and storage nodes: the real
HTTP server over `httptest`.

## System tests (end-to-end)

Run against the whole running system (local or Kubernetes). Each run creates fresh accounts in a
random place, so runs never interfere.

**`local-setup/e2e.mjs`: 92 checks.** One script that walks every feature in order: the storage
cluster (3 shards, each with a primary), accounts and login, inventory, stream tickets and SSE
streams, the GPS socket, a full delivery (match → accept → pickup → deliver, with notifications,
stock and capacity settled, and the volunteer hidden until they accept), shelter booking and
check-in/out, cancel, reject, no match, a transport trip, new stock matching a waiting request,
a shelter with a linked ride, removing resources, and forgot password with the code read from
Mailpit.

**k6 functional: 12 tests** (`tests/k6/functional/`), 1 user, every check must pass:
`health`, `auth`, `profile`, `password-reset`, `inventory`, `requests`, `delivery`, `handovers`,
`no-match`, `authorization` (every role-only endpoint refuses the other roles), `tickets`, `gps`.

## Load, stress and resilience tests (k6)

All except the last two replay a realistic mix (`tests/k6/lib/workload.js`): 55% people,
20% organisations, 20% volunteers, 5% logins, with 1 s of think time.

| Test | Shape | Passes when |
|---|---|---|
| `smoke` | 2 users, 30 s | every check passes |
| `load` | ramp to 50 users, hold (13 min) | < 1% errors, p95 < 800 ms |
| `stress` | 50 → 100 → 200 → 400 users (about 19 min) | p95 < 2 s; stops early above 10% errors |
| `spike` | 5 → 300 users in 10 s → 5 | < 5% errors, fast again afterwards |
| `soak` | 30 users for about 2 h | as `load`, the whole time (leaks, slow drift) |
| `breakpoint` | arrivals rise to 500/s | stops at 5% errors or p95 > 2 s; that rate is the capacity |
| `matching-throughput` | 2 new requests/s for 3 min | 95% matched, time to match p95 < 5 s |
| `gps-connections` | 100 volunteers streaming GPS | sockets open, handshake p95 < 1 s |
| `coordinator` | storage operations straight to the Coordinator (`mixed`, `hot-shard`, `contention` modes) | p95 < 500 ms; under contention no lost or doubled updates |

**Resilience** (`tests/k6/resilience/`): steady traffic (20 users, 5 min, under 2% errors)
while something breaks:

| Script | Breaks |
|---|---|
| `storage-failover.sh` | kills shard 0's primary storage node and reports how long until the replica is promoted |
| `pod-restart.sh` | rolling restart of a Deployment, or deleting one pod |
| `autoscaling.sh` | runs `stress` and logs each HPA's replicas and CPU every 15 s |

Commands, settings and the results of a first run: [`tests/k6/README.md`](../../tests/k6/README.md).

## Running them

```bash
tests/run-tests.sh                 # internal + integration: Go, Java, client
```

```bash
tests/run-tests.sh java request-service   # one service
```

```bash
node --experimental-websocket local-setup/e2e.mjs   # end-to-end, local run
```

```bash
tests/run-cluster-tests.sh         # end-to-end + k6 functional, against Kubernetes
```

```bash
k6 run tests/k6/performance/load.test.js
```
