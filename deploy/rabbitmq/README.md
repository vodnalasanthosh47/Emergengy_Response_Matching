# RabbitMQ topology

`definitions.json` is the single source of the shared exchanges, queues and bindings
(ARCHITECTURE.md §2.7). The broker loads it at boot (`rabbitmq.conf`), so the topology exists
before any service starts: a request published before the Matching Service is up still waits in
`matching.requests` instead of being dropped as unroutable.

| Entity | Type | Notes |
|---|---|---|
| `requests.exchange` | direct | `request.created` → `matching.requests` |
| `matching.retry.30s` / `.2m` / `.5m` | queues | message TTL, then dead-lettered back to `request.created` |
| `matching.dead` | queue | messages that failed 5 times |
| `notification.exchange` | topic | `notify.{role}.{id}`; alternate exchange `notification.unrouted` |
| `notification.unrouted` → `notification.push` | fanout → queue | events nobody is connected for (push fallback) |
| `live_tracking.exchange` | topic | `tracking.{request_id}`, transient GPS frames |

The Notification Service's per-pod queues (`notif.{pod}`, `track.{pod}`) are not here: each
replica creates its own exclusive queues.

The services' `DECLARE_EXCHANGES` / `DECLARE_TOPOLOGY` switches declare the same entities with
the same arguments; they are only needed against a broker that did not load this file.

`definitions.json` holds the local `guest` user (password `guest`, stored hashed). For any shared
or production broker, replace it with a dedicated user and a real password.
