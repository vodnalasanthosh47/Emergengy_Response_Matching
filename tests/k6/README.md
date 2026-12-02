# k6 tests

Tests that drive the running system through its real APIs, written for [k6](https://k6.io)
(`sudo snap install k6`). Every test makes fresh accounts in a random place, so they can run any
number of times against the same data and never interfere with each other.

```
lib/            config.js (URLs, thresholds), api.js (one helper per endpoint), workload.js (everyday traffic)
functional/     does each feature work? 1 user, 1 pass, every check must pass
performance/    how does it behave under traffic? same requests, many users
resilience/     does it keep working while something breaks?
run-functional.sh
```

## Where the tests point

The defaults match the local run (`local/run-all.sh`). Override with `-e`:

| Variable | Default |
|---|---|
| `RESOURCE_URL` / `REQUEST_URL` / `NOTIFY_URL` | `http://localhost:8082` / `8083` / `8085` |
| `BASE_URL` | unset; sets all three at once (the Kubernetes ingress) |
| `MATCHING_URL`, `COORDINATOR_URL`, `INTERNAL_TOKEN` | `http://localhost:8084`, `http://localhost:8091`, `local-dev-token` |
| `MAILPIT_URL` | `http://localhost:8025` (password reset only) |

## Functional tests

```bash
tests/k6/run-functional.sh
```

| Test | What it checks |
|---|---|
| `health` | every service is UP; 3 shards each with a primary, 6 storage nodes; the cluster view needs the internal token |
| `auth` | register each role, login, same answer for wrong password and unknown email, duplicate and invalid sign-ups, `GET /me` only with a real token |
| `profile` | change details and address (new geohash), volunteer capacity and seats, the duty switch, a password change signs out older tokens |
| `password-reset` | code by email (read from Mailpit), wrong code refused, reset token sets a new password once, old sessions signed out, a code is used up by 5 wrong guesses |
| `inventory` | add fixed and mobile resources, invalid ones refused, list and filter, deactivate and reactivate, only mobile ones move, other organisations get 403 |
| `requests` | invalid requests refused, a request is matched (stock reserved, volunteer assigned), only the people involved can see it, cancelling returns the stock |
| `delivery` | accept, wrong and right pickup code, wrong and right delivery code, capacity and stock settled, past tasks; a rejected offer is not offered again; a transport trip |
| `handovers` | a pickup waits until accepted, then moves to past handovers; a shelter booking and check-in |
| `no-match` | with nothing nearby a request keeps searching; retry rules; with `-e SHORT_MATCH_WINDOW=1` (and the Matching Service on `MATCH_WINDOW=20s`) it becomes UNFULFILLED and can be retried |
| `authorization` | every role-only endpoint refuses the other two roles (403) and anonymous calls (401); a token signed with another key is refused |
| `tickets` | who gets which stream ticket, streams refuse garbage, wrong-scope and expired tickets, a ticket is not a login token (about 35 s) |
| `gps` | the GPS socket opens with a gps ticket, a position snapshot is saved, other tickets are refused |

What flows over an open SSE stream (the notifications themselves) is not covered here: plain k6
has no SSE client. `local/e2e.mjs` checks it.

Against Kubernetes, where only the ingress is reachable and there is no Mailpit:

```bash
SKIP="password-reset" tests/k6/run-functional.sh -e BASE_URL=http://relieflink.local -e SKIP_INTERNAL=1
```

## Performance tests

All except the last two replay the same mix (`lib/workload.js`): 55% people (profile, their
requests, sometimes a new request that is then cancelled), 20% organisations (inventory,
handovers), 20% volunteers (tasks, profile), 5% logins, with 1 s of think time.

| Test | Shape | Default length | Passes when |
|---|---|---|---|
| `smoke` | 2 users | 30 s | every check passes |
| `load` | ramp to 50 users, hold | 13 min | under 1% errors, p95 under 800 ms |
| `stress` | 50 → 100 → 200 → 400 users | about 19 min | stops early above 10% errors; p95 under 2 s |
| `spike` | 5 → 300 users in 10 s → 5 | about 4.5 min | under 5% errors; quiet traffic fast again afterwards |
| `soak` | 30 users | about 2 h | as `load`, for the whole time |
| `breakpoint` | arrivals rise to 500/s | until it breaks (max 20 min) | stops itself at 5% errors or p95 over 2 s; the rate reached is the capacity |
| `matching-throughput` | 2 new requests/s near ample stock and volunteers | 3 min | 95% matched, `time_to_match` p95 under 5 s |
| `gps-connections` | 100 volunteers on the GPS socket, a frame every 3 s | about 4.5 min | sockets open, handshake p95 under 1 s |

| `coordinator` | storage operations straight to the Coordinator, rising to 500/s | until it breaks (max 10 min) | stops itself at 5% errors or p95 over 500 ms; see below |

```bash
k6 run tests/k6/performance/smoke.test.js
k6 run -e VUS=100 -e HOLD=5m tests/k6/performance/load.test.js
```

### The Coordinator on its own

`coordinator.test.js` calls the Coordinator's internal API directly (with the internal token), so
a limit it finds is the storage tier's, not the Spring services'. Its records go under the
collection `k6bench` with their own index fields, so the services never see them.

| Mode | What it does | What it tells you |
|---|---|---|
| `mixed` (default) | 70% reads, 25% writes (new records and read-then-update), 5% queries to every shard; arrivals rise until p95 passes 500 ms or 5% fail | operations per second the Coordinator handles: the rate shown when it stops |
| `hot-shard` | the same, every key routed to shard 0 (same `crc32(token) mod 3` as the Coordinator) | how much spreading keys over shards helps, compared with `mixed` |
| `contention` | 50 writers incrementing 5 counters with compare-and-set for 1 min | correctness under contention: every counter must equal its version − 1 (no lost or doubled update) |

```bash
k6 run tests/k6/performance/coordinator.test.js
k6 run -e MODE=hot-shard tests/k6/performance/coordinator.test.js
k6 run -e MODE=contention tests/k6/performance/coordinator.test.js
```

A first local run (everything on one laptop, all six storage nodes on one MongoDB): `mixed` held
p95 under 500 ms with no errors up to about 700 operations/s; `hot-shard` gave out at about the
same rate, so locally the limit is the machine and the shared MongoDB, not one shard.
`contention`: about 1,100 successful updates and 5,300 refused stale ones in 20 s, every counter
consistent. Expect different numbers on Kubernetes, where each storage node has its own database.

Sizes and lengths are `-e` settings, listed at the top of each file. Run `smoke` first. Send
results to a file with `--summary-export=result.json`, or to Grafana with `--out` once the
monitoring stack is set up.

## Resilience tests

Each runs `resilience/steady-traffic.test.js` (20 users, 5 min, under 2% errors allowed) while it
breaks something, then reports k6's exit code: 0 means users barely noticed.

| Script | Where | What it breaks |
|---|---|---|
| `storage-failover.sh` | local or `TARGET=k8s` | kills shard 0's primary storage node after 60 s, reports how long until the replica is promoted, then (locally) restarts the old one as a replica |
| `pod-restart.sh` | Kubernetes | `kubectl rollout restart` of `DEPLOYMENT` (default request-service), or `MODE=delete` to kill one pod |
| `autoscaling.sh` | Kubernetes | runs `stress` and logs each HPA's replicas and CPU every 15 s |

```bash
tests/k6/resilience/storage-failover.sh
DURATION=90s KILL_AFTER=30 tests/k6/resilience/storage-failover.sh
```

The Kubernetes scripts assume namespace `relieflink`, pods labelled `app=<deployment>`, storage
pods named after their node IDs, and the ingress at `BASE_URL` (default `http://localhost`).
Adjust with the variables at the top of each script once the manifests exist.
