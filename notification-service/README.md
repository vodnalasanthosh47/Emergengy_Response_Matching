# Notification Service

The live link to the apps (plan items N1–N8): event streams (SSE) for everyone, the volunteers'
GPS WebSocket, live tracking for users, the push fallback for people who are offline, and the
short-lived tickets that open those streams. Spring Boot 4, Java 21. Stateless apart from the
connections each replica holds; storage is reached through the Coordinator.

## Layout

```
src/main/java/com/spe/notification/
  NotificationServiceApplication.java
  config/          settings (AppProperties), PodIdentity (this replica's queue names), WebSocket
                   registration, Coordinator RestClient, Clock, executors, X-Request-Id filter
  controllers/     TicketController (POST /events/ticket), StreamController (the two SSE streams)
  websocket/       GpsWebSocketHandler (WS /tracking/ws), TicketHandshakeInterceptor (auth at handshake)
  services/        TicketService (N8)        EventStreamService (N2, N3)   TrackingService (N6)
                   GpsService (N5)           SnapshotService (N7)          KeepAliveScheduler
                   RequestAccess (who may follow a request)
  services/streams/ Subscriptions (streams per key + their broker binding), SseSender, Streams
  services/push/   PushService (N4), PushSender (+ LoggingPushSender), PushMessages
  messaging/       per-pod queues and their consumers, PushListener, BrokerBindings (bind/unbind),
                   BrokerRecovery (rebuild after an outage), BrokerStatus, publisher, local topology
  security/        StreamTickets (issue/verify), StreamAuthenticator, JWT checks, tokenVersion check
  repository/, models/, exceptions/, services/domain/   as in the other services
```

## Endpoints

| Method & path | Who | Purpose |
|---|---|---|
| `POST /events/ticket` | any role (login token) | `{scope}` → `{ticket, expiresIn: 30}`. Scopes: `events` (anyone), `gps` (volunteers), `tracking:{request_id}` (the request's owner). 400 unknown scope, 403 wrong role or not your request, 404 no such request |
| `GET /events?ticket=` | anyone | SSE: `event: resync` on open, then `event: notification` with `{event, payload, at}`; `: keep-alive` every 15 s |
| `GET /tracking/{request_id}/stream?ticket=` | the request's owner | SSE: `data: {lat, lng, at}` for each position of the volunteer |
| `WS /tracking/ws?ticket=` | volunteers | send `{lat, lng}` (on duty) or `{request_id, lat, lng}` (on a task); nothing is sent back |

Native apps may send `Authorization: Bearer <login token>` instead of `?ticket=` on the streams.
A refused stream or handshake gets a plain 401/403; an `EventSource` then reports an error and the
app fetches a fresh ticket.

## How it works

- **Tickets** (`aud: "stream"`, `scope`, `tv`, 30 s) open exactly one stream and are checked
  once, when it opens: signature, expiry, scope, role, and that the account's tokenVersion has not
  moved on (a password change stops new streams too). They are never accepted as login tokens.
- **Routing to the right replica:** each replica owns two exclusive queues, `notif.{pod}` and
  `track.{pod}`. A person's first stream on a replica binds `notif.{pod}` to
  `notify.{role}.{id}`; their last one unbinds it. Watching a request binds `track.{pod}` to
  `tracking.{request_id}`. One lock covers the connection map and the bind/unbind calls, so a
  quick reconnect can never leave someone connected but unbound.
- **Offline people:** an event bound by no replica falls through the exchange's alternate
  exchange into `notification.push`; the replicas compete for it, so each event is pushed once.
  An event that reaches a replica just after the person left is forwarded there too. Pushes never
  carry OTPs. `LoggingPushSender` logs instead of sending until a provider (e.g. FCM) is plugged in
  as another `PushSender` bean.
- **GPS:** frames for one of the volunteer's active requests are forwarded on
  `live_tracking.exchange` (transient, unconfirmed: the next frame replaces a lost one); frames for
  other requests are not, so nobody can fake a position on someone else's delivery. Every frame may
  become a position snapshot, at most once a minute per volunteer, which also moves
  `indexes.geoCell` so matching finds them where they are.
- **Shutdown (rolling updates):** every stream is closed as soon as shutdown starts, so apps
  reconnect to another replica at once instead of the pod waiting out the shutdown timeout.
- **GPS privacy:** positions are forwarded only for requests the volunteer has accepted and not
  finished; an offer they may still turn down never exposes their position.
- **Broker outage:** streams stay open with keep-alives; GPS frames are dropped (snapshots still
  saved). On reconnect the exclusive queues are declared again, every binding is restored, and
  every open stream gets a `resync`, since events published meanwhile were lost.

## Configuration

| Variable | Default |
|---|---|
| `PORT` | `8085` |
| `HOSTNAME` | the pod name (names the per-pod queues; random outside Kubernetes) |
| `COORDINATOR_URL` / `INTERNAL_TOKEN` / `COORDINATOR_TIMEOUT` | `http://localhost:8080` / `dev-token` / `5s` |
| `JWT_SECRET` | dev value; same in every service |
| `TOKEN_CACHE_TTL` / `STREAM_TICKET_TTL` | `60s` / `30s` |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` / `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `localhost` / `5672` / `guest` / `guest` |
| `DECLARE_TOPOLOGY` | `false`; `true` creates the shared exchanges and `notification.push` for local runs |
| `KEEP_ALIVE` / `STREAM_TIMEOUT` / `SNAPSHOT_INTERVAL` | `15s` / `55m` (below the ingress's 3600 s) / `60s` |
| `WS_ALLOWED_ORIGINS` | `*` (tickets, not cookies, authenticate the socket) |
| `CAS_RETRIES`, `RETRY_BACKOFF`, `QUERY_LIMIT`, `PUBLISH_CONFIRM_TIMEOUT` | as in the other services |

Readiness leaves RabbitMQ out on purpose: during a broker outage tickets are still issued and
streams stay open. Without a broker, Spring's listener containers log an error at each retry to
declare the per-pod queues; that stops once the broker is reachable.

## Run

```bash
DECLARE_TOPOLOGY=true mvn spring-boot:run
curl localhost:8085/actuator/health
```

## Test

```bash
mvn test
```

The flow tests run the app on a random port and use real HTTP and WebSocket clients, with the
Coordinator faked and RabbitMQ replaced by recorders (bindings, publishes, pushes).
