# Monitoring and logging

**Prometheus** collects metrics and evaluates the alert rules. **Grafana** shows the dashboards.
**Loki** stores the logs, which **Alloy** ships to it. **Alertmanager** emails the alerts.
The rules and dashboards are shared by both environments (`deploy/monitoring/`); only where
things run differs.

```mermaid
flowchart LR
  subgraph app["ReliefLink"]
    spring["4 Spring services<br/>/actuator/prometheus"]
    go["Coordinator + 6 storage nodes<br/>/metrics"]
    mq["RabbitMQ<br/>:15692/metrics"]
    mongo["MongoDB<br/>mongodb-exporter :9216<br/>(local only)"]
  end

  spring & go & mq & mongo -->|scrape every 10 s| prom["Prometheus :9090<br/>13 alert rules"]
  prom -->|firing alerts| am["Alertmanager :9093<br/>(local only)"] -->|email| mail["Mailpit :8025"]
  prom --> graf["Grafana :3000<br/>ReliefLink dashboards"]

  spring & go -->|JSON log lines| alloy["Alloy<br/>(local only)"] --> loki["Loki :3100<br/>(local only)"] --> graf
```

## Where it runs

| | Local (`MONITORING=1 local-setup/run-all.sh`) | Kubernetes (`monitoring` namespace) |
|---|---|---|
| Prometheus | http://localhost:9090, 7 days kept | http://prometheus.relieflink.local, 3 days kept, 2Gi PVC |
| Grafana | http://localhost:3000 | http://grafana.relieflink.local (read-only without logging in) |
| Finding targets | fixed list (`local-setup/monitoring/prometheus.yml`) | Kubernetes discovery: every pod annotated `prometheus.io/scrape: "true"` |
| Alerts | evaluated, emailed through Alertmanager to Mailpit | evaluated; shown in Prometheus (`/alerts`) and on the dashboard (no Alertmanager) |
| Logs | Alloy → Loki | `kubectl logs` (no Loki) |
| Dashboards | all 5 | 4 (all except Logs, which needs Loki) |

## What is monitored

The metrics endpoints are only for Prometheus: the ingress never routes `/actuator` or `/metrics`.

| Component | Endpoint | Metrics |
|---|---|---|
| All Spring services | `/actuator/prometheus` | HTTP requests by endpoint and status, latency (p95), JVM heap, CPU, threads |
| Request Service | same | requests received and finished by type and status; pickup/delivery codes refused |
| Matching Service | same | match attempts by outcome (matched, no match, unfulfilled), time to match (histogram) |
| Notification Service | same | open event and tracking streams, GPS sockets and frames, push results |
| Coordinator | `/metrics` | per shard: has a primary, term, election open or blocked; nodes by state (active, pending, down); which node is primary; storage requests by route, latency |
| Storage nodes | `/metrics` | requests by route and status, latency |
| RabbitMQ | `:15692/metrics`, `/metrics/detailed` | queue depths (`matching.requests`, retry queues, `matching.dead`), consumers |
| MongoDB (local) | `mongodb-exporter` | operations, connections |

Metric labels never hold IDs or record keys, so the number of time series stays small.

## Dashboards

All in Grafana's **ReliefLink** folder, provisioned automatically. They are generated from
`deploy/monitoring/grafana/generate_dashboards.py` and kept as JSON.

| Dashboard | Shows |
|---|---|
| **Services** | up/down for every component; per service: requests/s, 4xx and 5xx, p95 latency, slowest endpoints; JVM heap, CPU, threads; Go request rate and latency |
| **Requests & matching** | requests waiting, parked for retry, dead-lettered; time to match (median, p95); attempts by outcome; requests received and finished; refused codes |
| **Storage tier** | each shard's primary and whether it takes writes, terms, nodes by state, elections; Coordinator operations, latency, 409s and 503s; MongoDB. Kill a primary and watch the failover. |
| **Live updates & security** | open streams, GPS sockets and frames, push fallbacks; failed logins, password resets, refused tokens; firing alerts |
| **Logs** (local) | every service's logs, filtered by service and level, with search. Paste an `X-Request-Id` to follow one request across services. |

## Alerts

13 rules in `deploy/monitoring/prometheus/alerts.yml`:

| Group | Alert | Fires when | Severity |
|---|---|---|---|
| storage | ShardWithoutPrimary | a shard has no primary for 30 s (its writes fail) | critical |
| | ElectionBlocked | every live node is behind the last acknowledged write, for 1 min | critical |
| | StorageNodeDown | a shard runs without its replica for 2 min | warning |
| | CoordinatorDown | the Coordinator doesn't answer for 30 s | critical |
| services | ServiceDown | any target doesn't answer scrapes for 1 min | critical |
| | HighErrorRate | over 5% of a service's requests fail with 5xx, for 5 min | warning |
| | SlowResponses | p95 latency over 1 s for 10 min | warning |
| matching | DeadLetteredRequests | any request parked in `matching.dead` | warning |
| | MatchingBacklog | over 50 requests waiting for 5 min (add replicas?) | warning |
| | RequestsGoingUnfulfilled | a request found no help within its match window in the last hour | info |
| security | LoginFailureBurst | over 1 failed login/s for 2 min (password guessing?) | warning |
| | PasswordResetBurst | unusually many password-reset emails | warning |
| | CodeGuessing | pickup/delivery codes locked after wrong guesses, over 3 times in 10 min | warning |

Locally, Alertmanager sends them in groups (repeating every 4 h while still firing) to
`oncall@relieflink.local`. Read them in Mailpit.

## Logs

Every service logs one JSON object per line: the Spring services in ECS format, the Go services
with `slog`. Each Spring line carries the request's `requestId` (the `X-Request-Id` header).
Locally, Alloy reads `local-setup/logs/`, labels each line with its service and level, and sends
it to Loki. In Grafana → Explore → Loki:

```
{service="matching-service", level="error"}
```

```
{service=~".+"} | json | requestId="<X-Request-Id>"
```

On Kubernetes the same lines are in the pods' output:

```bash
kubectl -n relieflink logs deploy/request-service --tail=100
```
