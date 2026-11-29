# System Architecture Document

This document outlines the proposed distributed, event-driven microservices architecture for the Emergency Resource Matching System. The system is designed to be deployed on Kubernetes, providing high availability, real-time communication, and scalable spatial querying. Flows are specified in `FUNCTIONAL_REQUIREMENTS.md`, record layouts in `SCHEMA.md`, and step-by-step logic in `IMPLEMENTATION_PLAN.md`.

## 1. High-Level Architecture Overview

The system follows a Mediator pattern for data storage and a Publish-Subscribe pattern for asynchronous workflows. 

1. **Ingress Layer:** An NGINX Kubernetes Ingress Controller routes external HTTP, SSE and WebSocket traffic to the appropriate stateless microservice (§3).
2. **Business Domain Services:** Stateless microservices (Request Service, Resource Service, Notification Service) handle specific domain logic and scale horizontally via Kubernetes HPAs.
3. **Asynchronous Processing:** A Matching Service operates as a background worker, scaling based on RabbitMQ queue depth (via KEDA).
4. **Data Mediation Layer:** A single Coordinator Service acts as the gateway to the storage layer, hiding all sharding and replication logic from the upstream business services.
5. **Storage Layer:** Distributed MongoDB storage nodes deployed as StatefulSets: 3 shards, each with one primary and at least one replica, partitioned by `crc32(routing token) mod 3`. The token is the immutable `homeCell` geohash for resources and organisations, and an ID hash for requests, volunteers and users.

![Architecture diagram](ARCHITECTURE_DIAGRAM.svg)

```mermaid
flowchart LR
    Client([Clients]) --> NGINX[NGINX Ingress]
    NGINX --> REQ[Request Service]
    NGINX --> RES[Resource Service]
    NGINX <-->|SSE / WebSocket| NOTIF[Notification Service]

    REQ -->|request.created| RX{{requests.exchange}}
    RX --> MQ[[matching.requests]]
    MQ --> MATCH[Matching Service]
    MATCH -->|no match / error| RETRY[[matching.retry.30s / 2m / 5m<br/>TTL + DLX]]
    RETRY -->|dead-letter| RX
    MATCH -->|5 errors| DEAD[[matching.dead]]

    MATCH --> NX{{notification.exchange<br/>topic}}
    REQ --> NX
    NX --> NOTIF
    NX -.->|unroutable| AX{{notification.unrouted}} --> PUSH[[notification.push]] --> NOTIF
    NOTIF <-->|tracking.request_id| LT{{live_tracking.exchange}}

    REQ --> COORD[Coordinator Service]
    RES --> COORD
    MATCH --> COORD
    NOTIF -->|location snapshots| COORD

    COORD --> S0[(Shard 0<br/>primary + replica)]
    COORD --> S1[(Shard 1<br/>primary + replica)]
    COORD --> S2[(Shard 2<br/>primary + replica)]
    S0 & S1 & S2 -.->|register / heartbeat| COORD
```

> `ARCHITECTURE_DIAGRAM.svg` and the Mermaid diagram above reflect the current design. `ARCHITECTURE_DIAGRAM.png` is the original hand-drawn sketch, kept for reference only.

---

## 2. Functional Modules & Responsibilities

### 2.1 Request Service
*   **Role:** Manages the lifecycle of emergency requests and OTP verifications.
*   **Kubernetes Entity:** `Deployment` (Stateless, scaled via HPA).
*   **Key Tasks Implemented:**
    *   Handle `POST /requests` and generate structured Request schemas (including the user's `delivery_otp` and the type's fulfilment `mode`).
    *   Publish `request.created` messages to `requests.exchange` (with publisher confirms).
    *   Handle volunteer accept / reject / abandon, releasing reservations and republishing when a volunteer is unassigned.
    *   Handle OTP verification: `pickup_otp` entered by the organisation, `delivery_otp` entered by the volunteer (or by the shelter at check-in), with lockout after repeated failures.
    *   Handle trip start (`SERVICE`), user cancel and retry.
    *   Execute the per-mode state machine (`SCHEMA.md`).
    *   Publish user/organisation status events to `notification.exchange`.
    *   Serve role-filtered request views, the user's own requests, the volunteer task list and the organisation's pending handovers (`GET /requests/{id}`, `GET /requests`, `GET /tasks`, `GET /handovers`).
    *   Run the maintenance loop: republish lost `PENDING` requests, enforce acceptance/pickup/check-in timeouts, flag overdue deliveries, and finish pending releases of cancelled requests.

### 2.2 Resource Service
*   **Role:** Manages accounts, authentication, inventory, volunteer tracking, and organisation profiles.
*   **Kubernetes Entity:** `Deployment` (Stateless, scaled via HPA).
*   **Key Tasks Implemented:**
    *   Handle registration/login (JWT issuing; email uniqueness via `email:{hash}` claim records) and CRUD operations for Users, Volunteers, Organisations, and Resources.
    *   Handle forgot password: email a 6-digit code over SMTP, exchange the right code for a single-use reset token, and set the new password (revoking older JWTs).
    *   Process profile updates. A location change recalculates `geoCell` only; keys are immutable, so records never move between shards. A password change increments `tokenVersion`, revoking older JWTs.
    *   Allow manual status updates for inventory (`INACTIVE` / active) and the volunteer duty toggle (`UNAVAILABLE`).
    *   Let organisations list and view their own inventory (a scatter-gather query on `indexes.provider_org_id`, flagged `partial` if a shard is down).

### 2.3 Matching Service
*   **Role:** The algorithmic core responsible for pairing supply with demand.
*   **Kubernetes Entity:** `Deployment` (Worker, scaled via KEDA based on RabbitMQ metrics).
*   **Key Tasks Implemented:**
    *   Consume `matching.requests` with manual acks and bounded prefetch; processing is idempotent because RabbitMQ delivers at least once.
    *   Match by fulfilment mode: resources + volunteer (`DELIVERY`), a single shelter (`DIRECT`), or a volunteer with a vehicle (`SERVICE`).
    *   Query the Coordinator in two phases: first resources around the request, then volunteers around the first point they must reach. Rank by distance, and skip volunteers whose location is stale.
    *   Reserve entities via a **saga**: record the match intent on the request (`MATCHING`), reserve resources, then the volunteer, each with a conditional write; compensate (release reservations) on any failure. Records live on different shards, so there is no cross-document transaction; per-document optimistic concurrency plus idempotent reservation markers (`reservations[request_id]`, `active_request_ids`) keep it consistent.
    *   Widen the search ring as attempts grow (≈15 → 25 → 35 km). Route unmatched requests to a retry queue whose delay grows with attempts (30 s → 2 min → 5 min), and mark them `UNFULFILLED` after 2 hours of searching. Requeue failed messages through `matching.retry.30s`, and park them in `matching.dead` after repeated errors.
    *   Publish assignment events to `notification.exchange`.

### 2.4 Notification Service
*   **Role:** Maintains real-time communication bridges with client applications.
*   **Kubernetes Entity:** `Deployment` (Stateless, scaled via HPA).
*   **Key Tasks Implemented:**
    *   Issue short-lived, single-scope stream tickets (`POST /events/ticket`) for browser SSE and WebSocket connections, checking the scope against the caller's role (and, for `tracking:{request_id}`, that the caller owns the request).
    *   Hold open Server-Sent Events (SSE) connections with Users, Volunteers and Organisations for push alerts. For each connection, the holding replica binds its per-pod queue to `notify.{recipientType}.{recipientId}` on `notification.exchange`, and sends a `resync` event so the client refreshes its state.
    *   Consume `notification.push` (competing consumers) to send exactly one fallback push notification for events with no online recipient.
    *   Hold open WebSocket connections with Volunteers for GPS ingestion (task tracking, plus periodic on-duty location).
    *   Route ephemeral GPS coordinates (live tracking) from Volunteers to Users via `live_tracking.exchange` without touching the database.
    *   Persist a throttled location snapshot (at most every 60 s per volunteer) to `current_location` / `indexes.geoCell` via the Coordinator, for proximity matching.

### 2.5 Coordinator Service
*   **Role:** The single source of truth for database topology and the sole router for storage operations.
*   **Kubernetes Entity:** `Deployment` (`replicas: 1` to ensure strict registry consistency).
*   **Key Tasks Implemented:**
    *   Maintain an in-memory registry of storage nodes (`nodeId → shardId, address, role, state, lastSeen, term, consistentUpTo`) and per-shard state (`primary`, `term`, `lastAckTerm`, election status) via `POST /internal/nodes/register` and `POST /internal/nodes/heartbeat`.
    *   Implement **hybrid sharding**: parse the routing token (middle key segment) and route to shard `crc32(token) mod 3`. The token is the `homeCell` geohash for resources and organisations, and the ID prefix for requests, volunteers and users. The Coordinator treats both the same way.
    *   Replicate writes: CAS on the primary, then synchronously forward the resulting record to all live replicas before acknowledging. Every write carries the shard term. If a replica fails, the term is raised and pushed to the surviving nodes before the write is acknowledged.
    *   Detect node failures (3 missed heartbeats → `DOWN`, term raised) and fail over by promoting an `ACTIVE` replica.
    *   When a shard has no live primary (cold start, Coordinator restart, whole shard down), hold an election. It waits for all expected nodes (or a timeout), considers only nodes whose term proves they hold every acknowledged write, and refuses to elect a stale node.
    *   Synchronise a recovering node (`SYNCING` → `ACTIVE`): stream `GET /internal/sync?since=` from the primary (the primary's copy wins), repair keys the node changed that the primary never saw, then send `sync-complete`.
    *   Serve `POST /internal/query` as a scatter-gather across the targeted shards (`partial` / `truncated` flags).
    *   Expose `POST /internal/admin/force-elect/{shardId}`, an operator escape hatch that elects the best available node of a shard stuck waiting for an up-to-date node, accepting possible loss.
*   **Restart behaviour:** The registry is in memory only. After a restart, nodes re-register on their next heartbeat (the Coordinator answers `404` to unknown nodes). Each shard holds an election and returns `503` until it closes: as soon as all expected nodes have registered (seconds), or after 60 s at most. Pod-recovery demos should therefore target other services, or account for this window.

### 2.6 Storage Nodes (MongoDB)
*   **Role:** The physical persistence layer.
*   **Kubernetes Entity:** `StatefulSet` per shard (stable network IDs and persistent volumes; each pod knows its `shardId` from configuration).
*   **Key Tasks Implemented:**
    *   Run a standalone `mongod` engine per node (journaling on, all writes with `{w: 1, j: true}`), with a small storage agent exposing the internal API.
    *   Maintain the strict Base Database Wrapper schema (`_id`, `value`, `indexes`, `version`, `updatedAt`, `deleted`), plus the local `_meta` document (`term`, `syncing`, `consistentUpTo`).
    *   Accept three write modes chosen by the Coordinator (`X-Write-Mode`):
        *   `cas`: primary writes; `409` if `expectedVersion` mismatches; a create may overwrite a tombstone.
        *   `replicate`: applied when the incoming `version` is greater than or equal to the stored one.
        *   `repair`: sync-only overwrite or delete, conditioned on the node's current version.
    *   Persist a higher term carried by a write (`X-Term`) before applying it, unless the node is syncing.
    *   Register on startup, then send periodic HTTP heartbeats reporting `term` and `consistentUpTo`.
    *   Execute `indexes.*` queries, serve `GET /internal/sync?since=` for recovery, and purge tombstones older than 7 days.
*   **Internal API:**
    *   `PUT/GET/DELETE /internal/data/{key}`
    *   `POST /internal/query`
    *   `GET /internal/sync?since={ts}`
    *   `POST /internal/admin/term`, `POST /internal/admin/sync-state` (`begin`, optionally with wipe / `complete`)

### 2.7 Message Broker (RabbitMQ)
*   **Role:** The decoupled event bus bridging synchronous user actions with asynchronous background tasks.
*   **Kubernetes Entity:** `StatefulSet` (persistent volume for durable queues) or Managed Service.
*   **Topology ownership:** All shared exchanges, queues and bindings are declared once in a definitions file (`deploy/rabbitmq/definitions.json`) that the broker loads at startup. Services only check passively that the entities they use exist, and stay not-ready until they do. Startup order therefore doesn't matter, and argument mismatches between services can't occur. The only entities services declare themselves are the Notification Service's per-pod queues (`notif.{pod}`, `track.{pod}`).
*   **Topology:**

| Exchange / Queue | Type | Purpose |
|---|---|---|
| `requests.exchange` | Direct exchange | Receives `request.created` messages (new requests, unassignments, retries, sweeps). |
| `matching.requests` | Durable queue, bound with `request.created` | Worker queue consumed by Matching Service replicas. |
| `matching.retry.30s`, `matching.retry.2m`, `matching.retry.5m` | Durable queues, each with a fixed message TTL, dead-lettering to `requests.exchange` / `request.created` | Delayed retries, with the delay growing as attempts increase. One queue per delay avoids head-of-line blocking from mixed per-message TTLs. `.30s` also takes failed-processing retries. |
| `matching.dead` | Durable queue | Parking lot for messages that failed `MAX_MESSAGE_ERRORS` times; inspected manually. |
| `notification.exchange` | Topic exchange, alternate exchange `notification.unrouted` | Routes `notify.{recipientType}.{recipientId}` events to the replica holding that recipient's SSE connection. |
| `notification.unrouted` → `notification.push` | Fanout exchange → durable queue | Catches events with no online recipient; one replica sends the fallback push. |
| `live_tracking.exchange` | Topic exchange, transient messages | Routes `tracking.{request_id}` GPS frames from the volunteer's WebSocket replica to the user's SSE replica. |
| `notif.{pod}`, `track.{pod}` | Exclusive auto-delete queues (per Notification pod) | Bound per connected client / tracked request. Events are lost if the pod dies, and clients recover state via `resync`. |

*   **Broker outage:** RabbitMQ is a single instance. Its durable queues and persistent messages sit on a persistent volume and survive a pod restart. While it is down, the system degrades but keeps working:

| Area | Behaviour while RabbitMQ is down | Recovery |
|---|---|---|
| New requests | Saved to storage. The publish fails, so the API returns `202 Accepted` instead of `201`. | The Request Service sweeper republishes `PENDING` requests older than 10 min. |
| Reject / abandon / timeouts / retry | State changes are saved; the `request.created` publish is skipped. | Same sweeper. |
| Matching | Consumers are disconnected and matching pauses. Unacked messages stay in the queue. KEDA keeps the current replica count. | Consumers reconnect automatically, and unacked messages are redelivered (processing is idempotent). |
| Accept / pickup / deliver / cancel / profile | Unaffected: these are storage writes. Notifications about them are dropped (logged), and the API calls still succeed. | Clients re-read state on `resync` (below). |
| SSE notifications | Connections stay open with keep-alives only; events published during the outage are lost. | The Notification Service re-declares its per-pod queues, restores all bindings, and sends `resync` to every open connection. |
| Live tracking | GPS frames are dropped; the user's map freezes. The location snapshot is still saved, since it goes to storage. | Resumes with the next frame. |
| Push fallback | Not sent. | Not replayed: push is best-effort. |

Nothing that changes a request's state depends on the broker. The broker carries only matching work (recovered by the sweeper and redelivery) and notifications (recovered by `resync`), so an outage delays matching and silences notifications but loses no data.

## 3. Ingress & Routing

| Path prefix | Service | Notes |
|---|---|---|
| `/auth`, `/me`, `/resources` | Resource Service | |
| `/auth/password/*` | Resource Service | `limit-rps` on `/auth/password/*` (code brute-force and email flooding protection) |
| `/requests`, `/tasks`, `/handovers` | Request Service | `limit-rps` on `/requests/*/pickup`, `/deliver`, `/checkin` (OTP brute-force protection) |
| `/events`, `/tracking` | Notification Service | SSE and WebSocket: `proxy-buffering: off`, `proxy-read-timeout` / `proxy-send-timeout: 3600`, HTTP/1.1 upgrade headers. Access logs record the path without the query string (stream tickets travel in `?ticket=`). |
| `/internal/*` | — | **Never exposed** through the Ingress |
| `/` (everything else) | Web client (static files) | Single-page app; unknown paths serve `index.html`. Its screen paths never start with an API prefix above, so a page reload is never sent to a service. |

The Ingress generates an `X-Request-Id` for every request (or keeps one the client sent) and forwards it.

## 4. Security

*   **Clients:** JWT (HS256, shared secret in a Kubernetes `Secret`) carrying `sub`, `role` and `tokenVersion`. Passwords are stored as bcrypt hashes.
*   **Streams:** Browsers cannot attach headers to SSE or WebSocket connections, so stream endpoints accept a **stream ticket** in the URL. It is a JWT with `aud: "stream"`, one scope (`events`, `tracking:{request_id}` or `gps`) and a 30 s expiry, issued by the Notification Service (`POST /events/ticket`). It is valid only for opening that stream, and is rejected by every other endpoint. Native apps may use the `Authorization` header instead.
*   **Internal APIs:** Every call to the Coordinator and storage agents (including registration and heartbeats) must carry `X-Internal-Token`, a shared secret from a Kubernetes `Secret`.
*   **NetworkPolicies:**
    *   The Coordinator only accepts traffic from application pods (`tier=app`) and storage pods (registration and heartbeats).
    *   Storage pods only accept traffic from the Coordinator.
    *   RabbitMQ only accepts traffic from application pods.
*   **OTPs:** 6-digit, CSPRNG-generated, compared in constant time, locked after 5 failures, never sent in push notifications or general read APIs.

## 5. Observability

*   **Correlation:** `X-Request-Id` from the Ingress is forwarded on every internal HTTP call and set as the AMQP `correlation_id`. Consumers adopt it from the message.
*   **Logs:** Structured JSON on stdout (`ts`, `service`, `pod`, `level`, `correlationId`, `msg`, plus key IDs such as `request_id`), collected by the cluster's log stack.
*   **Health:** Each service exposes `/health` (liveness) and `/ready`. Readiness gates startup on the RabbitMQ entities existing and the Coordinator being reachable. Once a service is up, a later broker outage does **not** make it unready (see §2.7, "Broker outage"); otherwise the ingress would turn a degraded broker into a full outage.
*   **Metrics (optional):** Queue depth (also used by KEDA), match latency, shard node states and terms, and failed-write counts.

## 6. Design Trade-offs

*   **Hybrid sharding:** The high-volume, hot-spot-prone collections are spread by ID hash, so a disaster in one region does not overload a single shard: requests arrive in regional bursts, and volunteers write their location every minute. Resources and organisations stay geohash-sharded. This keeps a clear geographic data distribution for the demo, and lets stationary-resource searches skip shards owning none of the searched cells (a modest saving: a 9-cell search touches all 3 shards about 92% of the time). The cost is that a disaster region's resources can still concentrate on one shard. These collections are written far less often (registration, reservations), so the effect is small. Proximity searches over ID-hashed collections always fan out to all shards, which they would mostly do anyway.
*   **Synchronous replication with terms:** Waiting for all live replicas raises write latency. A failed replica is dropped from the write path, so writes continue with fewer copies, but the term mechanism ensures a stale node is never elected afterwards. The cost is that a shard whose only up-to-date node is lost stays unavailable (or needs a forced election) rather than silently losing data.
*   **Single Coordinator:** Keeps routing and failover decisions consistent without a consensus protocol. The costs:
    *   a brief unavailability window on Coordinator restart;
    *   after a restart, the last acknowledged term is reconstructed from the nodes that register. If the only up-to-date node of a shard is also down at that moment, and stays down past the 60 s election timeout, a stale node can be elected. This is mitigated by waiting for all expected nodes, and accepted as a known limitation.
*   **Events as hints:** Notifications are not persisted per user. Clients treat them as triggers to re-read state, which keeps the Notification Service stateless.
*   **Single RabbitMQ instance:** It is simpler to run than a cluster, at the cost of the degraded mode described in §2.7. A quorum-queue cluster would remove that mode if needed later.
*   **Expanding search:** Searching nearby first keeps assignments local, and widening the radius and backing off the retry delay over 2 hours avoids giving up too early in a sparse area. The cost is that a ≈25 km match may be offered after about 1.5 minutes of failed local attempts, and a ≈35 km one after about 8 minutes.
