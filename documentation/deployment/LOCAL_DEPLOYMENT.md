# Local deployment (Docker Compose)

For development and testing on one machine, before Kubernetes
(see [KUBERNETES_DEPLOYMENT.md](KUBERNETES_DEPLOYMENT.md)).

## Deployment model

A **hybrid** model: Docker Compose runs only the **third-party infrastructure**, and every
service of ours runs **directly on the host** as a process (built from source, no images). That
way you can edit, rebuild and restart one service in seconds, or run it from an IDE or debugger.

- **Containers** (`local-setup/infra.compose.yml`): RabbitMQ, MongoDB and Mailpit. Optional
  profiles add monitoring (Prometheus, Alertmanager, Loki, Alloy, Grafana) and secops (SonarQube).
- **Host processes** (`local-setup/run-all.sh`): the Coordinator, 6 storage nodes (3 shards ×
  2 nodes), the 4 Spring services and the Vite dev server for the client.
- Every container port is bound to `127.0.0.1` only. Nothing is reachable from outside the machine.
- One `mongod` holds a separate database for each storage node, so the shards stay isolated
  without six MongoDB containers.
- The Vite dev server proxies the API paths to the services, just as the client's nginx does
  in Kubernetes, so the app calls only its own origin either way.

```mermaid
flowchart LR
  browser([Browser]) --> vite["Client<br/>Vite dev server :5173"]

  subgraph host["Host processes"]
    vite -->|API proxy| res["Resource :8082"]
    vite --> req["Request :8083"]
    vite -->|SSE / WebSocket| notif["Notification :8085"]
    match["Matching :8084"]
    coord["Coordinator :8091"]
    subgraph shards["Storage nodes :8101–8106"]
      s0["shard 0<br/>a / b"]
      s1["shard 1<br/>a / b"]
      s2["shard 2<br/>a / b"]
    end
    res & req & match & notif --> coord
    res & req & match & notif --> shards
    coord -. health / elections .-> shards
  end

  subgraph compose["Docker Compose (127.0.0.1 only)"]
    mq[("RabbitMQ :5672<br/>UI :15672")]
    mongo[("MongoDB :27017<br/>one DB per storage node")]
    mail["Mailpit<br/>SMTP :1025 · UI :8025"]
    mon["monitoring profile<br/>Prometheus · Loki · Alloy · Grafana"]
    sonar["secops profile<br/>SonarQube :9000"]
  end

  res & req & match & notif <--> mq
  shards --> mongo
  res --> mail
  mon -. scrapes / collects logs .-> host
```

## How it differs from Kubernetes

| | Local (Compose) | Kubernetes |
|---|---|---|
| Our services | host processes, built from source | images from Docker Hub, 2–4 replicas each |
| Client | Vite dev server (proxies the API) | nginx serving the build (proxies the API) |
| MongoDB | one `mongod`, one database per storage node | StatefulSet with a volume |
| Secrets | fixed dev values (`INTERNAL_TOKEN=local-dev-token`) | Ansible vault → Kubernetes Secret |
| Way in | `localhost` ports | ingress: `relieflink.local` (client only) |

## Run it

Needs Docker, Go, Java 21 with Maven, and Node 20. Run everything from the project root.

```bash
local-setup/run-all.sh                  # containers, then every service, waiting for each
MONITORING=1 local-setup/run-all.sh     # same, plus the monitoring stack
```

Logs are in `local-setup/logs/<name>.log`. Then open:

| What | Where |
|---|---|
| App | http://localhost:5173 |
| Emails (password reset, alerts) | http://localhost:8025 |
| RabbitMQ management | http://localhost:15672 (guest / guest) |
| Grafana / Prometheus (monitoring) | http://localhost:3000 / http://localhost:9090 |
| Coordinator cluster view | `curl -H 'X-Internal-Token: local-dev-token' localhost:8091/internal/cluster` |

Check every feature end to end:

```bash
node --experimental-websocket local-setup/e2e.mjs
```

Stop:

```bash
local-setup/stop-all.sh          # stop everything, keep the data
local-setup/stop-all.sh --wipe   # also delete MongoDB data and the Coordinator's state
```

SonarQube runs on its own, because it needs about 2 GB of memory:

```bash
docker compose -f local-setup/infra.compose.yml --profile secops up -d --wait sonarqube
```
