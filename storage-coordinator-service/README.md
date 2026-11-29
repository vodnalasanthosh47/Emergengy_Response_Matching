# Storage Coordinator

The single entry point to storage. Other services call only the Coordinator; it tracks every
storage node, routes each key to its shard, replicates writes, handles failover and catches
returning nodes up. Storage nodes know nothing about each other.

## Layout

```
main.go                startup wiring, background loop, graceful shutdown
config/                settings from environment variables
models/                node and shard state, saved state, request/response bodies
repository/            the state file (the only code that touches disk)
services/cluster/      in-memory view of nodes and shards and the rules that change it:
                       registration, heartbeats, failure detection, promotion, elections
services/data/         calls to storage nodes: routed reads, replicated writes,
                       recovery sync, scatter-gather queries
services/router/       route table (/health open, /internal/* behind X-Internal-Token)
services/middleware/   X-Internal-Token check
controllers/           HTTP handlers: parse, call a service, write JSON
tests/                 unit tests against fake storage nodes (exported API only)
```

## How it works

Each shard has one **primary** and its **replicas**. A node is `PENDING` when it registers,
`SYNCING` while it catches up, `ACTIVE` once up to date, and `DOWN` after 3 missed heartbeats or a
failed call.

- **Term:** a per-shard number that goes up when an ACTIVE node goes DOWN or a primary changes.
  Every write carries it, so a node with a lower term provably missed writes.
- **lastAckTerm:** the term of the last acknowledged write. Only a node with at least this term
  may win an election. It is saved to `STATE_FILE` before a write is acknowledged.
- **Failover:** a dead primary is replaced at once by an ACTIVE replica. With none, an election
  waits for all `NODES_PER_SHARD` nodes or `ELECTION_TIMEOUT`, then picks the freshest
  eligible node. Meanwhile the shard answers 503.
- **Writes:** primary first (`cas`), then every ACTIVE and SYNCING replica (`replicate`). A
  replica that misses the write is marked DOWN and the survivors get a higher term before the 200.
- **Recovery sync:** a PENDING node copies what the primary changed since its `consistentUpTo`
  (minus `SYNC_OVERLAP`), then repairs keys only it changed. Data older than `TOMBSTONE_TTL` is
  wiped and copied in full.

## Endpoints

| Method & path | Purpose |
|---|---|
| `GET /health` | liveness (no token) |
| `GET /internal/data/{key}` | read from the primary or an ACTIVE replica; 404 passed through, 503 if none |
| `PUT /internal/data/{key}` | `{value, indexes, expectedVersion}`; 0 = create; 409 on a stale version |
| `DELETE /internal/data/{key}?expectedVersion=v` | tombstone write |
| `POST /internal/query` | `{filter, limit}` → `{docs, partial, truncated}`; limit is per shard |
| `POST /internal/nodes/register` | storage node joins (always as a PENDING replica) |
| `POST /internal/nodes/heartbeat` | storage node is alive; 404 = register again |
| `GET /internal/cluster` | every shard and node, for operators and demos |
| `POST /internal/admin/force-elect/{shardId}` | elect the freshest live node now, **accepting possible loss of acknowledged writes** |

Keys look like `collection:routingToken:id`; the shard is `crc32(routingToken) mod SHARD_COUNT`.

## Configuration

| Variable | Default |
|---|---|
| `PORT` | `8080` |
| `INTERNAL_TOKEN` | `dev-token` (must match the storage nodes) |
| `SHARD_COUNT` | `3` |
| `NODES_PER_SHARD` | `2` |
| `HEARTBEAT_INTERVAL` | `2s` (must match the storage nodes) |
| `MISSED_HEARTBEATS` | `3` |
| `ELECTION_TIMEOUT` | `60s` |
| `TOMBSTONE_TTL` | `168h` (must match the storage nodes) |
| `SYNC_OVERLAP` | `30s` |
| `STATE_FILE` | `state.json` (`/data/state.json` in the Docker image) |

## Deployment notes

- Run **exactly one** Coordinator.
- `STATE_FILE` must live on persistent storage. In Kubernetes this means three things:
  - a PersistentVolumeClaim mounted at `/data`;
  - `securityContext.fsGroup: 65532`, so the nonroot user can write to it;
  - `replicas: 1` with `strategy: Recreate` (or a StatefulSet), so two pods never share the volume.

  Without a persistent volume, every restart forgets `lastAckTerm`, and a stale node could win an election.
- A corrupt state file stops startup on purpose. Inspect it, then fix or remove it.

## Run

```bash
go run .
curl localhost:8080/health
curl -H 'X-Internal-Token: dev-token' localhost:8080/internal/cluster
```

## Test

```bash
go test -race ./...
```
