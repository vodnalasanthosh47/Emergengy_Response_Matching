# Storage Node

An agent that runs next to one `mongod`. It stores whatever the Coordinator sends it and knows
nothing about other shards: routing, replication, failover and recovery are the Coordinator's job.

## Layout

```
main.go                startup wiring, background loops, graceful shutdown
config/                settings from environment variables
models/                stored records, _meta, request/response bodies
repository/            the only code that talks to MongoDB
services/              rules: write modes, terms, query filter, sync, membership, purge
services/router/       route table (/health open, /internal/* behind X-Internal-Token)
services/middleware/   X-Internal-Token check
controllers/           HTTP handlers: parse, call a service, write JSON
tests/                 unit tests (exported API only)
```

## Endpoints

| Method & path | Purpose |
|---|---|
| `GET /health` | liveness (no token) |
| `PUT /internal/data/{key}` | write; `X-Write-Mode: cas \| replicate \| repair`, optional `X-Term` |
| `GET /internal/data/{key}?raw=true` | read one record (`raw` includes tombstones) |
| `POST /internal/query` | `{filter, limit}` over `indexes.*` and `updatedAt` |
| `GET /internal/sync?since=&keysOnly=` | NDJSON stream of records changed since a time |
| `POST /internal/admin/term` | `{term}`: raise the stored term |
| `POST /internal/admin/sync-state` | `{action: begin\|complete, wipe, term}` |

Calls out: `POST {COORDINATOR_URL}/internal/nodes/register` on start, then
`/internal/nodes/heartbeat` every `HEARTBEAT_INTERVAL`, both carrying `{term, consistentUpTo}`.

## Configuration

| Variable | Default |
|---|---|
| `PORT` | `8081` |
| `MONGO_URI` | `mongodb://localhost:27017` |
| `MONGO_DB` | `storage` |
| `SHARD_ID` | `0` |
| `NODE_ID` | hostname |
| `NODE_ADDRESS` | `http://localhost:$PORT` |
| `COORDINATOR_URL` | `http://localhost:8080` |
| `INTERNAL_TOKEN` | `dev-token` |
| `HEARTBEAT_INTERVAL` | `2s` |
| `TOMBSTONE_TTL` | `168h` (7 days) |

## Run

```bash
docker run -d --name mongo -p 27017:27017 mongo:7
go run .
curl localhost:8081/health
```

## Test

```bash
go test ./...
```
