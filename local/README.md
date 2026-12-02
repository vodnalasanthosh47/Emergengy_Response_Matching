# Local run

Runs the whole system on one machine for testing, before Kubernetes. Only the third-party pieces
run in containers (RabbitMQ, MongoDB, Mailpit); every service of ours runs directly on the host.

| What | Where |
|---|---|
| App (Vite dev server) | http://localhost:5173 |
| Password-reset emails (Mailpit) | http://localhost:8025 |
| RabbitMQ management | http://localhost:15672 (guest / guest) |
| Coordinator | `localhost:8091` (8080 is often taken by Jenkins) |
| Storage nodes | `8101`–`8106`: shard 0 a/b, shard 1 a/b, shard 2 a/b; one database each in the single mongod |
| Resource / Request / Matching / Notification | `8082` / `8083` / `8084` / `8085` |

Needs Docker (Desktop), Go, Java 21 with Maven, and Node 20.

**Starting services by hand?** Use the same settings as `run-all.sh`: every service needs
`COORDINATOR_URL=http://localhost:8091` and `INTERNAL_TOKEN=local-dev-token` (the defaults point at
port 8080, which Jenkins usually holds), the storage nodes need their `SHARD_ID` / `NODE_ID` /
`MONGO_DB`, and the infra containers must be up (`docker compose -f local/infra.compose.yml up -d`).

## Start and stop

```bash
local/run-all.sh
```

Builds everything, starts the containers, then the Coordinator, the six storage nodes, the four
Spring services and the client, waiting for each to answer. Logs: `local/logs/<name>.log`.
RabbitMQ loads every shared exchange, queue and binding at boot from
`deploy/rabbitmq/definitions.json`, so the services can be started in any order and any way
(script, IDE, `mvn spring-boot:run`) without the `DECLARE_*` switches.

```bash
local/stop-all.sh          # stop everything, keep the data
local/stop-all.sh --wipe   # also delete MongoDB data and the Coordinator's state
```

## Monitoring and security tools

```bash
MONITORING=1 local/run-all.sh     # also Prometheus, Alertmanager, Loki, Alloy, Grafana
```

Grafana at http://localhost:3000, Prometheus at http://localhost:9090; alert emails land in Mailpit.
Every service logs JSON lines (Spring: ECS, Go: slog), which Alloy sends to Loki. See
`deploy/monitoring/README.md`.

SonarQube (about 2 GB of memory) runs on its own profile:
`docker compose -f local/infra.compose.yml --profile secops up -d sonarqube`. See `secops/README.md`.

## Check every feature

```bash
node --experimental-websocket local/e2e.mjs
```

Drives the running system through its real APIs and prints one line per check (68 in all): the
storage cluster and elections, accounts and login, inventory, stream tickets and SSE streams,
the GPS socket and position snapshots, a full delivery (match, notifications, accept, live
tracking, pickup and delivery with codes, stock and capacity settled), a shelter booking and
check-in, cancel, reject, no match, a transport trip, and forgot password with the code read
from Mailpit. Each run registers fresh accounts in a random place, so runs never interfere.

## Failover by hand

```bash
kill "$(cat local/run/storage-0-a.pid)"     # shard 0's primary
curl -s -H 'X-Internal-Token: local-dev-token' localhost:8091/internal/cluster
```

After about 6 s the Coordinator promotes the other node of the shard (higher term) and writes
continue. Start the node again with the same settings as in `run-all.sh` and it syncs from the
new primary before taking writes.
