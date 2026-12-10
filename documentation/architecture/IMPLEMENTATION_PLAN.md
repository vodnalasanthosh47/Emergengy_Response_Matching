# Implementation Plan

This is the pre-implementation plan: for every functionality (user-facing or internal) it states, as pseudo-code, which functions run, which service they talk to, and over which channel (HTTP / RabbitMQ / SSE / WebSocket). When a step grows large it is split out into its own functionality and referenced by ID.

Read alongside `FUNCTIONAL_REQUIREMENTS.md` (the *what*), `SCHEMA.md` (record layout, fulfilment modes, lifecycle) and `ARCHITECTURE.md` (components, ingress, security).

---

## 0. Conventions

### 0.1 Notation

| Notation | Meaning |
|---|---|
| `HTTP PUT coordinator /internal/data/{key}` | Synchronous HTTP call to another service. |
| `PUBLISH exchange [routingKey] msg` | Publish to RabbitMQ (persistent unless stated). `PUBLISH default ["q"]` sends straight to queue `q`. |
| `ON QUEUE q (msg)` | RabbitMQ consumer handler (manual ack unless stated). |
| `ON HTTP POST /path` | HTTP endpoint exposed by the owning service. |
| `→ C4` | "call functionality C4" (defined elsewhere in this file). |
| `raise Abort(409, "...")` | Stop and return that HTTP status to the caller (see C10). |
| `NO_CHANGE` | Returned by a mutate function to skip the write (used for idempotency). |
| `doc.changed` | True only if *this* `store.update` call performed the write. Side effects (notifications, publishes) run only when it is true. |

### 0.2 Functionality index

| ID | Functionality | Owner | Implements |
|---|---|---|---|
| C1–C11 | Common library (geo, keys, storage client, auth, messaging, OTP, reservations, errors, logging) | shared lib | cross-cutting rules |
| R1–R10 | Accounts, login, profile, duty, resources (register, update, list, view), forgot password | Resource Service | FR01, FR02, FR04, FR19 |
| Q1–Q15 | Create, respond, unassign, pickup, start trip, deliver, check-in, cancel, retry, view, maintenance, handover list | Request Service | FR03, FR07, FR08, FR10, FR16–FR18 |
| M1–M10 | Matching consumer, plan building, saga, retries | Matching Service | FR05, FR06 |
| N1–N8 | SSE, event delivery, push fallback, GPS ingest, live tracking, stream tickets | Notification Service | FR06, FR09 |
| K1–K11 | Registry, heartbeat, terms, elections, routing, replication, sync, query | Coordinator | FR11–FR15 |
| D1–D7 | Storage agent: lifecycle, writes, reads, queries, sync, admin, purge | Storage Node | FR11–FR15 |

### 0.3 Constants

| Name | Value | Used by |
|---|---|---|
| `GEOHASH_PRECISION` | 5 | C1 |
| `SHARD_COUNT` / `NODES_PER_SHARD` | 3 / 2 | K6, K7 |
| `HEARTBEAT_INTERVAL` / `MISSED_HEARTBEATS` | 5 s / 3 | D1, K4 |
| `ELECTION_TIMEOUT` | 60 s | K6 |
| `SYNC_OVERLAP` | 30 s | K10 |
| `TOMBSTONE_TTL` | 7 days | K10, D7 |
| `CAS_RETRIES` | 5 | C4 |
| `QUERY_LIMIT` | 200 (per shard) | M4, M6, Q14, R8 |
| `MATCH_SCHEDULE` | retry delay by attempt (C7); every attempt widens the ring 1 → `MAX_SEARCH_RING` | M4, M6, M8 |
| `MATCH_WINDOW` | 2 h of searching before `UNFULFILLED` | M8 |
| retry queue TTLs | `matching.retry.30s` / `.2m` / `.5m` | M8, M10 |
| `MAX_MESSAGE_ERRORS` | 5 | M10 |
| `MAX_ALLOCATIONS` | 3 | M5 |
| `OTP_LENGTH` / `OTP_MAX_FAILURES` / `OTP_LOCK` | 6 / 5 / 15 min | C7 |
| `TOKEN_CACHE_TTL` | 60 s | C5 |
| `STREAM_TICKET_TTL` | 30 s | C5, N8 |
| `SNAPSHOT_INTERVAL` | 60 s | N7 |
| `LOCATION_STALE` | 15 min | M6 |
| `MAINTENANCE_INTERVAL` | 60 s | Q14 |
| `SWEEP_AGE` / `SETTLE_AGE` | 10 min (above the longest retry delay) / 1 min | Q14 |
| `ACCEPT_TIMEOUT` / `PICKUP_TIMEOUT` / `DELIVERY_OVERDUE` / `CHECKIN_TIMEOUT` | 10 min / 2 h / 6 h / 12 h | Q14 |
| `EMAIL_CLAIM_STALE` | 5 min | R2 |
| `RESET_CODE_TTL` / `RESET_MAX_ATTEMPTS` / `RESET_RESEND_AFTER` / `RESET_TOKEN_TTL` | 10 min / 5 / 60 s / 10 min | R10 |

---

## 1. Common Library (linked into every service)

### C1 — Geo helpers
```
geo.encode(lat, lng) -> cell
    return geohash(lat, lng, GEOHASH_PRECISION)

geo.ring(cell, k) -> set<cell>
    cells = {cell}
    repeat k times:
        cells = cells ∪ { neighbours(c) for c in cells }   # 8 neighbours each
    return cells                                          # k=1 → 9 cells, k=2 → 25 cells

geo.distanceKm(a, b) -> float
    return haversine(a.lat, a.lng, b.lat, b.lng)
```

### C2 — Keys
```
GEO_SHARDED = {"resource", "organisation"}       # everything else is ID-hash sharded

makeKey(collection, homeCell = null) -> key
    u = uuid4()
    if collection in GEO_SHARDED: return "{collection}:{homeCell}:{u}"     # geohash sharding
    return "{collection}:{hex(u)[0:8]}:{u}"                                 # ID-hash sharding
    # "email" claims build their own deterministic key from the email hash (R2)

parseKey(key) -> (collection, routingToken)
    parts = key.split(":", 2)
    return parts[0], parts[1]
```

### C3 — buildIndexes(key, value)
```
(collection, token) = C2 parseKey(key)
base = collection in GEO_SHARDED ? { collection, homeCell: token } : { collection }
switch collection:
    "request":      return base + { geoCell: value.location.geoCell, type: value.type,
                                    status: value.status, releasePending: value.releasePending,
                                    user_id: value.user_id }
    "resource":     return base + { geoCell: value.location.geoCell, type: value.type, status: value.status,
                                    quantityAvailable: value.quantityAvailable,
                                    provider_org_id: value.provider_org_id }
    "volunteer":    loc = value.current_location ?? value.location
                    return base + { geoCell: loc.geoCell, status: value.available_status,
                                    currentCapacity: value.currentCapacity,
                                    transportSeats: value.transportSeats }
    "organisation", "user":
                    return base + { geoCell: value.location.geoCell }
    "email":        return { collection: "email" }
```
Every write goes through C4, which always calls C3, so `indexes` can never drift from `value`.

### C4 — Storage client (talks to the Coordinator only)
All calls carry `X-Internal-Token` and `X-Request-Id` (C11).
```
store.get(key) -> doc
    resp = HTTP GET coordinator /internal/data/{key}
    404 -> raise NotFound ; 503 -> raise Unavailable
    return resp.body                       # {key, value, indexes, version, updatedAt}

store.create(key, value) -> doc
    for attempt in 1..CAS_RETRIES:
        resp = HTTP PUT coordinator /internal/data/{key}
               body {value, indexes: C3(key, value), expectedVersion: 0}
        200 -> return resp.body
        409 -> if attempt > 1:              # an earlier attempt may have landed before its 503
                   doc = store.get(key)
                   if doc.version == 1 and doc.value == value: return doc
               raise AlreadyExists
        503 -> sleep(backoff(attempt)); continue
    raise Unavailable

store.update(key, mutate) -> doc (with doc.changed)
    for attempt in 1..CAS_RETRIES:
        doc = store.get(key)
        newValue = mutate(deepCopy(doc.value))  # may raise Abort / return NO_CHANGE
        if newValue == NO_CHANGE: doc.changed = false; return doc
        resp = HTTP PUT coordinator /internal/data/{key}
               body {value: newValue, indexes: C3(key, newValue), expectedVersion: doc.version}
        200 -> d = resp.body; d.changed = true; return d
        409 -> continue                    # someone else wrote first: re-read and re-apply
        503 -> sleep(backoff(attempt)); continue
    raise Unavailable

store.query(filter, limit) -> {docs, partial, truncated}
    return HTTP POST coordinator /internal/query body {filter, limit}
```
**Rule:** every `mutate` must check the current state first and return `NO_CHANGE` if its effect is already present. This makes every write safe to retry.

### C5 — Auth
```
hashPassword(pw)              -> bcrypt(pw)
verifyPassword(pw, h)         -> bcrypt_verify(pw, h)
issueToken(id, role, tv)      -> JWT{sub: id, role, tv, exp: now+24h} signed with shared secret (K8s Secret)

requireAuth(req, roles) -> claims                         # normal HTTP calls
    claims = verifyJWT(req.header.Authorization) or raise Abort(401)
    if claims.aud == "stream": raise Abort(401)            # a stream ticket is not a login token
    return checkClaims(claims, roles)

checkClaims(claims, roles) -> claims
    if claims.role not in roles: raise Abort(403)
    current = tokenCache.get(claims.sub)                   # per-replica cache, TTL = TOKEN_CACHE_TTL
    if current == null:
        current = C4 store.get(claims.sub).value.tokenVersion ; tokenCache.put(claims.sub, current)
    if claims.tv < current: raise Abort(401, "token revoked")
    return claims

# Browsers cannot set headers on EventSource (SSE) or WebSocket, so streams accept a ticket in the URL.
issueStreamTicket(claims, scope) -> JWT{sub, role, tv, aud: "stream", scope, exp: now + STREAM_TICKET_TTL}
    # scope ∈ "events" | "tracking:{request_id}" | "gps"

requireStreamAuth(req, scope, roles) -> claims           # used only by N2, N5, N6
    if req.header.Authorization present: return requireAuth(req, roles)    # native apps may send headers
    t = verifyJWT(req.query.ticket) or raise Abort(401)
    if t.aud != "stream" or t.scope != scope: raise Abort(401)
    return checkClaims(t, roles)
    # checked only when the stream opens; a reconnect needs a fresh ticket (N8)
```

### C6 — Messaging
```
mq.connect(usedEntities, onRecover = null)    # on service start
    open connection + confirm-mode channel
    for e in usedEntities: exchangeDeclarePassive(e) / queueDeclarePassive(e)
    # entities come from deploy/rabbitmq/definitions.json; until the FIRST successful check,
    # /readyz reports not-ready and connect retries every 5 s
    on connection lost:                          # broker outage (see ARCHITECTURE.md §2.7)
        mq.up = false ; reconnect with backoff (1 s → 30 s) ; consumers are re-registered automatically
        on reconnect: mq.up = true ; if onRecover: onRecover()
    # /readyz does NOT flip during an outage: HTTP services keep serving (writes still work,
    # publishes degrade as below), so the ingress doesn't turn a broker outage into a total outage

mq.publish(exchange, routingKey, msg, persistent=true, headers={})
    channel.basicPublish(exchange, routingKey, json(msg),
                         deliveryMode = persistent ? 2 : 1, headers,
                         correlation_id = C11 currentCorrelationId())
    channel.waitForConfirms(timeout=2s) or raise PublishFailed

notify(recipientType, recipientId, event, payload)      # recipientType ∈ user|volunteer|organisation
    try:
        mq.publish("notification.exchange", "notify.{recipientType}.{recipientId}",
                   {recipientType, recipientId, event, payload, at: now})
    except PublishFailed:
        log("warn", "notification dropped", {recipientId, event})     # best-effort: never fails the caller
    # unbound keys fall through the alternate exchange to notification.push (N4)

publishRequestCreated(req) -> bool
    try:
        mq.publish("requests.exchange", "request.created",
                   {request_id: req.request_id, type: req.type, geoCell: req.location.geoCell})
        return true
    except PublishFailed:
        log("warn", "request.created not published; sweeper will retry", {request_id})
        return false                                      # Q14 step 1 republishes PENDING requests
```

### C7 — Domain helpers & OTP
```
TYPE_CONFIG = {                         # mirrors SCHEMA.md "Request Types & Fulfilment Modes"
    WATER:     {mode: DELIVERY, unit: "L",     loadPerUnit: 1.0},
    FOOD:      {mode: DELIVERY, unit: "kg",    loadPerUnit: 1.0},
    MEDICINE:  {mode: DELIVERY, unit: "units", loadPerUnit: 0.1},
    SHELTER:   {mode: DIRECT,   unit: "beds"},
    TRANSPORT: {mode: SERVICE,  unit: "seats"} }

UNIT_TABLE = {                          # accepted input units (matched case-insensitively) → factor
    WATER:     {L: 1, litre: 1, liter: 1, litres: 1, liters: 1, mL: 0.001},
    FOOD:      {kg: 1, g: 0.001},
    MEDICINE:  {unit: 1, units: 1},
    SHELTER:   {bed: 1, beds: 1},
    TRANSPORT: {seat: 1, seats: 1} }
COUNTABLE  = {MEDICINE, SHELTER, TRANSPORT}            # whole numbers only

normaliseQuantity(type, qty, metric) -> (qty', unit)
    factor = UNIT_TABLE[type][lowercase(metric)] or raise Abort(400, "unsupported unit")
    if not (qty > 0): raise Abort(400, "quantity must be positive")
    q = round(qty * factor, 3)                         # no float noise in stored quantities
    if type in COUNTABLE and q is not whole: raise Abort(400, "must be a whole number")
    if q <= 0: raise Abort(400, "quantity too small")
    return q, TYPE_CONFIG[type].unit

genOtp() -> zero-padded string of OTP_LENGTH digits from a CSPRNG

MATCH_SCHEDULE = [                      # chosen by the request's matchAttempts so far
    { upTo: 2, ring: 1, retryQueue: "matching.retry.30s" },   # 3×3 cells  ≈ 15 km block
    { upTo: 5, ring: 2, retryQueue: "matching.retry.2m"  },   # 5×5 cells  ≈ 25 km block
    { upTo: ∞, ring: 3, retryQueue: "matching.retry.5m"  } ]  # 7×7 cells  ≈ 35 km block
scheduleFor(attempts) = first s in MATCH_SCHEDULE where attempts <= s.upTo

deriveResourceStatus(r)
    if r.status == "INACTIVE": return "INACTIVE"
    return r.quantityAvailable > 0 ? "AVAILABLE" : "DEPLETED"

deriveVolunteerStatus(v)
    if v.available_status == "UNAVAILABLE": return "UNAVAILABLE"
    return v.currentCapacity > 0 ? "AVAILABLE" : "OCCUPIED"

verifyOtp(requestId, field, given)       # field ∈ pickup_otp | delivery_otp
    r = C4 store.get(requestId).value
    if r.otpLockedUntil != null and now < r.otpLockedUntil: raise Abort(429, "OTP locked")
    if r[field] != null and constantTimeEquals(given, r[field]):
        if r.otpFailures > 0: C4 store.update(requestId, v => { v.otpFailures = 0; return v })
        return
    C4 store.update(requestId, v =>
        v.otpFailures += 1
        if v.otpFailures >= OTP_MAX_FAILURES:
            v.otpLockedUntil = now + OTP_LOCK ; v.otpFailures = 0
        return v)
    raise Abort(400, "invalid OTP")
```

### C8 — Reservation operations (each one idempotent)
```
reserveResource(resourceId, requestId, qty)
    C4 store.update(resourceId, r =>
        if requestId in r.reservations: return NO_CHANGE
        if r.status != "AVAILABLE" or r.quantityAvailable < qty: raise Abort(409, "insufficient")
        r.reservations[requestId] = qty
        r.quantityAvailable -= qty
        r.status = deriveResourceStatus(r)
        return r)

releaseResource(resourceId, requestId)            # undo: stock goes back
    C4 store.update(resourceId, r =>
        if requestId not in r.reservations: return NO_CHANGE
        r.quantityAvailable += r.reservations.pop(requestId)
        r.status = deriveResourceStatus(r)
        return r)

consumeReservation(resourceId, requestId)         # goods handed over / beds taken
    C4 store.update(resourceId, r =>
        if requestId not in r.reservations: return NO_CHANGE
        r.reservations.pop(requestId)             # quantity was already deducted at reserve time
        return r)

reserveVolunteer(volunteerId, requestId, load)
    C4 store.update(volunteerId, v =>
        if requestId in v.active_request_ids: return NO_CHANGE
        if v.available_status != "AVAILABLE" or v.currentCapacity < load: raise Abort(409, "busy")
        v.active_request_ids.append(requestId)
        v.currentCapacity -= load
        v.available_status = deriveVolunteerStatus(v)
        return v)

releaseVolunteer(volunteerId, requestId, load, completed = false)
    C4 store.update(volunteerId, v =>
        if requestId not in v.active_request_ids: return NO_CHANGE
        v.active_request_ids.remove(requestId)
        v.currentCapacity += load
        if completed: v.successfulRuns += 1
        v.available_status = deriveVolunteerStatus(v)
        return v)
```

### C9 — settleReservations(req, completed = false)
Used wherever a request gives up its reservations: compensation (M8), unassign (Q3), cancellation and completion (Q13).
```
for a in req.allocations:
    if a.pickedUpAt != null: C8 consumeReservation(a.resource_id, req.request_id)  # handed over: keep deducted
    else:                    C8 releaseResource(a.resource_id, req.request_id)     # never collected: restore
if req.assigned_volunteer_id:
    C8 releaseVolunteer(req.assigned_volunteer_id, req.request_id, req.volunteerLoad, completed)
```
Every call is a no-op if already applied, so C9 can be re-run safely after a crash.

### C10 — Error mapping (every HTTP service)
| Internal | HTTP |
|---|---|
| validation failure | 400 |
| `Abort(401/403)` | 401 / 403 |
| `NotFound` | 404 |
| `AlreadyExists`, `Abort(409)` | 409 |
| `Abort(429)` (OTP lockout) | 429 |
| `Unavailable`, `PublishFailed` | 503 |

### C11 — Correlation & logging
```
HTTP middleware:   cid = req.header["X-Request-Id"] ?? uuid4() ; set context cid ; echo in response header
AMQP consumer:     set context cid = msg.correlation_id ?? uuid4()
outgoing HTTP:     add header X-Request-Id = cid          (C4 does this)
outgoing AMQP:     correlation_id = cid                    (C6 does this)
log(level, msg, fields) -> stdout JSON {ts, service, pod, level, correlationId: cid, msg, ...fields}
```

---

## 2. Resource Service

### R1 — Register account (FR01)
```
ON HTTP POST /auth/register {userType, name, email, contact, password, lat, lng, totalCapacity?, transportSeats?}
    validate fields per userType (volunteer: totalCapacity > 0, transportSeats ≥ 0)
    collection = userType                          # "user" | "volunteer" | "organisation"
    cell  = C1 geo.encode(lat, lng)
    id    = C2 makeKey(collection, cell)              # cell used only for organisations (geo-sharded)
    → R2 claimEmail(email, id)                      # raises 409 if email is taken
    value = { <collection>_id: id, name, email, contact, tokenVersion: 1,
              passwordHash: C5 hashPassword(password),
              location: {lat, lng, geoCell: cell}, createdAt: now }
    if volunteer:
        value += { totalCapacity, currentCapacity: totalCapacity, transportSeats: transportSeats ?? 0,
                   available_status: "AVAILABLE", active_request_ids: [], successfulRuns: 0,
                   current_location: null }
    C4 store.create(id, value)
    return 201 { id, token: C5 issueToken(id, collection, 1) }
```

### R2 — claimEmail(email, accountId)
Makes email uniqueness atomic without a cross-shard query.
```
h   = sha256(lowercase(email))
key = "email:{h[0:8]}:{h}"                         # deterministic, so it lands on a single shard
try:
    C4 store.create(key, { email_key: key, accountId, claimedAt: now })
except AlreadyExists:
    claim = C4 store.get(key).value
    if claim.accountId == accountId: return        # our own earlier attempt
    if accountExists(claim.accountId): raise Abort(409, "email already registered")
    if now - claim.claimedAt < EMAIL_CLAIM_STALE: raise Abort(409, "registration in progress")
    # previous registration crashed after claiming: take the claim over
    C4 store.update(key, c => c.accountId == claim.accountId
                              ? {email_key: key, accountId, claimedAt: now}
                              : raise Abort(409))

accountExists(id): try C4 store.get(id); return true except NotFound: return false
```

### R3 — Login (FR01)
```
ON HTTP POST /auth/login {email, password}
    h = sha256(lowercase(email))
    claim   = C4 store.get("email:{h[0:8]}:{h}")          or raise Abort(401)
    account = C4 store.get(claim.value.accountId)         or raise Abort(401)
    if not C5 verifyPassword(password, account.value.passwordHash): raise Abort(401)
    id = claim.value.accountId
    return 200 { id, token: C5 issueToken(id, collectionOf(id), account.value.tokenVersion) }
```

### R4 — Get / update profile (FR02)
```
ON HTTP GET /me
    claims = C5 requireAuth(any)
    doc = C4 store.get(claims.sub)
    return 200 strip(doc.value, ["passwordHash", "tokenVersion"]) + { updatedAt: doc.updatedAt }

ON HTTP PUT /me {name?, contact?, lat?, lng?, pushToken?, transportSeats?, totalCapacity?, oldPassword?, newPassword?}
    claims = C5 requireAuth(any)
    doc = C4 store.update(claims.sub, v =>
        apply name / contact / pushToken if present
        if transportSeats present (volunteer): v.transportSeats = transportSeats
        if totalCapacity present (volunteer):
            inUse = v.totalCapacity - v.currentCapacity
            if totalCapacity < inUse: raise Abort(409, "capacity in use")
            v.totalCapacity = totalCapacity ; v.currentCapacity = totalCapacity - inUse
            v.available_status = C7 deriveVolunteerStatus(v)
        if lat, lng present:
            v.location = {lat, lng, geoCell: C1 geo.encode(lat, lng)}   # key unchanged: no shard move
        if newPassword present:
            if not C5 verifyPassword(oldPassword, v.passwordHash): raise Abort(403)
            v.passwordHash = C5 hashPassword(newPassword)
            v.tokenVersion += 1                                       # revokes older JWTs
        return v)
    resp = strip(doc.value, ["passwordHash", "tokenVersion"])
    if newPassword present: resp.token = C5 issueToken(claims.sub, claims.role, doc.value.tokenVersion)
    return 200 resp
```

### R5 — Volunteer duty toggle (FR02)
```
ON HTTP PUT /me/duty {onDuty}
    claims = C5 requireAuth(["volunteer"])
    C4 store.update(claims.sub, v =>
        if onDuty:
            if v.available_status != "UNAVAILABLE": return NO_CHANGE
            v.available_status = v.currentCapacity > 0 ? "AVAILABLE" : "OCCUPIED"
        else:
            if v.available_status == "UNAVAILABLE": return NO_CHANGE
            v.available_status = "UNAVAILABLE"               # stops new matches; active tasks continue
        return v)
    return 200
```

### R6 — Register resource (FR04)
```
ON HTTP POST /resources {type, is_mobile, lat, lng, totalQuantity, measuringMetric}
    claims = C5 requireAuth(["organisation"])
    if TYPE_CONFIG[type].mode not in [DELIVERY, DIRECT]: raise Abort(400, "not a resource type")
    (qty, unit) = C7 normaliseQuantity(type, totalQuantity, measuringMetric)
    cell = C1 geo.encode(lat, lng)
    id   = C2 makeKey("resource", cell)
    C4 store.create(id, { resource_id: id, provider_org_id: claims.sub, type, is_mobile,
                          location: {lat, lng, geoCell: cell},
                          totalQuantity: qty, quantityAvailable: qty, reservations: {},
                          measuringMetric: unit, status: "AVAILABLE", createdAt: now })
    return 201 { resource_id: id }
```

### R7 — Update resource status / location (FR04 step 5)
```
ON HTTP PUT /resources/{id} {active?, lat?, lng?}
    claims = C5 requireAuth(["organisation"])
    C4 store.update(id, r =>
        if r.provider_org_id != claims.sub: raise Abort(403)
        if active == false: r.status = "INACTIVE"            # existing reservations are still honoured
        if active == true and r.status == "INACTIVE":
            r.status = r.quantityAvailable > 0 ? "AVAILABLE" : "DEPLETED"
        if lat, lng present:
            if not r.is_mobile: raise Abort(400, "stationary resource")
            r.location = {lat, lng, geoCell: C1 geo.encode(lat, lng)}
        return r)
    return 200
```

### R8 — List own resources (FR04 step 6)
```
ON HTTP GET /resources?status=&type=
    claims = C5 requireAuth(["organisation"])
    filter = { "indexes.collection": "resource", "indexes.provider_org_id": claims.sub }
    if status present: require status in [AVAILABLE, DEPLETED, INACTIVE] else Abort(400)
                       filter["indexes.status"] = status
    if type present:   require TYPE_CONFIG[type].mode in [DELIVERY, DIRECT] else Abort(400)
                       filter["indexes.type"] = type
    res = C4 store.query(filter, limit = QUERY_LIMIT)    # resources are geo-sharded: every shard is asked
    return 200 { resources: [resourceView(d) for d in res.docs],
                 partial: res.partial,                    # a shard was down: the list may be incomplete
                 truncated: res.truncated }               # more than QUERY_LIMIT on a shard

resourceView(doc) = doc.value + { version: doc.version, updatedAt: doc.updatedAt }
```

### R9 — View one resource (FR04 step 6)
```
ON HTTP GET /resources/{id}
    claims = C5 requireAuth(["organisation"])
    if C2 parseKey(id).collection != "resource": raise NotFound   # never read other records through this path
    doc = C4 store.get(id)                                        # NotFound → 404
    if doc.value.provider_org_id != claims.sub: raise Abort(403)
    return 200 resourceView(doc)
```

### R10 — Forgot password (FR19)
Unknown emails get exactly the answers known ones get, so the flow reveals nothing about who has an account.
```
ON HTTP POST /auth/password/forgot {email}
    try id = C4 store.get(C2 emailClaimKey(email)).value.account_id ; acc = C4 store.get(id).value
    except NotFound: return 202
    if acc.passwordReset and now < acc.passwordReset.sentAt + RESET_RESEND_AFTER: return 202   # quietly
    code = 6 random digits (CSPRNG)
    C4 store.update(id, a => { a.passwordReset = { codeHash: bcrypt(code), expiresAt: now + RESET_CODE_TTL,
                                                  attempts: 0, sentAt: now }; return a })
    SMTP send(acc.email, "Your password reset code", code)        # failure → 503
    return 202

ON HTTP POST /auth/password/verify {email, code}
    acc = (as above) or raise Abort(400, "invalid or expired code")
    r = acc.passwordReset
    if r == null or now >= r.expiresAt: raise Abort(400, "invalid or expired code")
    if bcrypt_verify(code, r.codeHash):
        doc = C4 store.update(id, a => { if a.passwordReset?.codeHash != r.codeHash: raise Abort(400)
                                        a.passwordReset = null; return a })      # the code works once
        return 200 { resetToken: JWT{sub: id, tv: doc.value.tokenVersion, aud: "reset", exp: now + RESET_TOKEN_TTL} }
    C4 store.update(id, a => { if a.passwordReset?.codeHash != r.codeHash: return NO_CHANGE
                              a.passwordReset.attempts += 1
                              if a.passwordReset.attempts >= RESET_MAX_ATTEMPTS: a.passwordReset = null
                              return a })
    raise Abort(400, "invalid or expired code")

ON HTTP POST /auth/password/reset {resetToken, newPassword}
    t = verifyJWT(resetToken) with aud == "reset" or raise Abort(400)   # no role claim: never a login token
    doc = C4 store.update(t.sub, a => { if a.tokenVersion != t.tv: raise Abort(400, "already used")
                                       a.passwordHash = bcrypt(newPassword); a.tokenVersion += 1
                                       a.passwordReset = null; return a })   # tv bump: single use, logs out every device
    return 200 { id: t.sub, token: C5 issueToken(t.sub, role, doc.value.tokenVersion) }
```

---

## 3. Request Service

### Q1 — Create emergency request (FR03)
```
ON HTTP POST /requests {type, quantityRequired, measuringMetric, lat, lng, details, destination?}
    claims = C5 requireAuth(["user"])
    cfg = TYPE_CONFIG[type] or raise Abort(400, "unknown type")
    if cfg.mode == SERVICE and destination == null: raise Abort(400, "destination required")
    (qty, unit) = C7 normaliseQuantity(type, quantityRequired, measuringMetric)
    cell = C1 geo.encode(lat, lng)
    id   = C2 makeKey("request")                       # ID-hash sharded
    req  = { request_id: id, user_id: claims.sub, type, mode: cfg.mode,
             quantityRequired: qty, measuringMetric: unit,
             location: {lat, lng, geoCell: cell},
             destination: cfg.mode == SERVICE ? destination : null,
             details, timeOfRequest: now, status: "PENDING",
             matchedAt: null, acceptedAt: null, inTransitAt: null, completedAt: null, cancelledAt: null,
             allocations: [], assigned_volunteer_id: null, volunteerLoad: 0,
             rejected_volunteer_ids: [], matchAttempts: 0, matchingSince: now,
             releasePending: false, overdue: false,
             pickup_otp: null, delivery_otp: C7 genOtp(), otpFailures: 0, otpLockedUntil: null }
    C4 store.create(id, req)
    published = retry up to 3× until C6 publishRequestCreated(req)
    if published: return 201 { request_id: id, delivery_otp: req.delivery_otp }
    return 202 { request_id: id, delivery_otp: req.delivery_otp }      # broker down: Q14 step 1 publishes it later
```

### Q2 — Accept / reject / abandon task (FR07)
```
ON HTTP POST /requests/{id}/respond {action}
    claims = C5 requireAuth(["volunteer"])
    req = C4 store.get(id).value
    if req.assigned_volunteer_id != claims.sub: raise Abort(403)

    switch action:
      "ACCEPT":
        doc = C4 store.update(id, r =>
            if r.status == "ACCEPTED": return NO_CHANGE
            if r.status != "MATCHED" or r.mode == DIRECT or r.assigned_volunteer_id != claims.sub:
                raise Abort(409)
            r.status = "ACCEPTED"; r.acceptedAt = now
            return r)
        if doc.changed: C6 notify("user", req.user_id, "ACCEPTED", {request_id: id})
      "REJECT":  → Q3 unassignAndRequeue(id, claims.sub, from = ["MATCHED"])
      "ABANDON": → Q3 unassignAndRequeue(id, claims.sub, from = ["ACCEPTED"])
    return 200
```

### Q3 — unassignAndRequeue(id, volunteerId, from) → changed
Used by Q2 (reject/abandon) and Q14 (acceptance/pickup timeouts). Locking the request into `REQUEUING` *first* means a concurrent pickup (Q4) or cancel (Q8) is refused, so stock can't be released while goods are being handed over.
```
doc = C4 store.update(id, r =>
    if r.status == "REQUEUING" and volunteerId in r.rejected_volunteer_ids: return NO_CHANGE   # retry
    if r.status not in from or r.assigned_volunteer_id != volunteerId: raise Abort(409)
    if any(a.pickedUpAt != null for a in r.allocations): raise Abort(409, "goods already picked up")
    r.status = "REQUEUING"
    r.rejected_volunteer_ids.append(volunteerId)
    return r)
→ Q12 finishRequeue(id)
return doc.changed
```

### Q4 — Verify pickup OTP (FR08a, `DELIVERY`)
```
ON HTTP POST /requests/{id}/pickup {resource_id, pickup_otp}
    claims = C5 requireAuth(["organisation"])
    req = C4 store.get(id).value
    if req.mode != DELIVERY: raise Abort(409)
    if not any(a.resource_id == resource_id for a in req.allocations): raise Abort(404)
    if C4 store.get(resource_id).value.provider_org_id != claims.sub: raise Abort(403)
    C7 verifyOtp(id, "pickup_otp", pickup_otp)

    doc = C4 store.update(id, r =>                         # 1) request first: blocks unassign/cancel
        if r.status not in ["ACCEPTED", "IN_TRANSIT"]: raise Abort(409)
        a = allocation of resource_id in r.allocations
        if a.pickedUpAt != null: return NO_CHANGE
        a.pickedUpAt = now
        if all(x.pickedUpAt != null for x in r.allocations):
            r.status = "IN_TRANSIT"; r.inTransitAt = now
        return r)
    C8 consumeReservation(resource_id, id)                 # 2) resource (idempotent; always run on retry)
    if doc.changed:
        C6 notify("volunteer", req.assigned_volunteer_id, "PICKUP_CONFIRMED", {request_id: id, resource_id})
        if doc.value.status == "IN_TRANSIT":
            C6 notify("user", req.user_id, "EN_ROUTE", {request_id: id})
    return 200 { status: doc.value.status }
```
OTP brute-forcing is limited by C7's lockout and by an NGINX rate limit on the OTP endpoints.

### Q5 — Start trip (FR08b, `SERVICE`)
```
ON HTTP POST /requests/{id}/start
    claims = C5 requireAuth(["volunteer"])
    doc = C4 store.update(id, r =>
        if r.mode != SERVICE or r.assigned_volunteer_id != claims.sub: raise Abort(403)
        if r.status == "IN_TRANSIT": return NO_CHANGE
        if r.status != "ACCEPTED": raise Abort(409)
        r.status = "IN_TRANSIT"; r.inTransitAt = now
        return r)
    if doc.changed: C6 notify("user", doc.value.user_id, "EN_ROUTE", {request_id: id})
    return 200
```

### Q6 — Verify delivery OTP & complete (FR10a, `DELIVERY` / `SERVICE`)
```
ON HTTP POST /requests/{id}/deliver {delivery_otp}
    claims = C5 requireAuth(["volunteer"])
    req = C4 store.get(id).value
    if req.assigned_volunteer_id != claims.sub or req.mode == DIRECT: raise Abort(403)
    if req.status == "COMPLETED": → Q13 finishRelease(id); return 200    # idempotent retry
    if req.status != "IN_TRANSIT": raise Abort(409)
    C7 verifyOtp(id, "delivery_otp", delivery_otp)

    doc = C4 store.update(id, r =>                         # 1) request first, flagged for settlement
        if r.status == "COMPLETED": return NO_CHANGE
        if r.status != "IN_TRANSIT": raise Abort(409)
        r.status = "COMPLETED"; r.completedAt = now; r.releasePending = true
        return r)
    → Q13 finishRelease(id)                                # 2) free the volunteer (+1 successful run)
    if doc.changed: C6 notify("user", req.user_id, "COMPLETED", {request_id: id})
    return 200
```

### Q7 — Shelter check-in (FR10b, `DIRECT`)
```
ON HTTP POST /requests/{id}/checkin {delivery_otp}
    claims = C5 requireAuth(["organisation"])
    req = C4 store.get(id).value
    if req.mode != DIRECT: raise Abort(409)
    a = req.allocations[0]
    if C4 store.get(a.resource_id).value.provider_org_id != claims.sub: raise Abort(403)
    if req.status == "COMPLETED": → Q13 finishRelease(id); return 200
    C7 verifyOtp(id, "delivery_otp", delivery_otp)

    doc = C4 store.update(id, r =>
        if r.status == "COMPLETED": return NO_CHANGE
        if r.status != "MATCHED": raise Abort(409)
        r.allocations[0].pickedUpAt = now                  # "checked in" → C9 consumes, not releases
        r.status = "COMPLETED"; r.completedAt = now; r.releasePending = true
        return r)
    → Q13 finishRelease(id)
    if doc.changed: C6 notify("user", req.user_id, "COMPLETED", {request_id: id})
    return 200
```

### Q8 — Cancel request (FR17)
```
ON HTTP POST /requests/{id}/cancel
    claims = C5 requireAuth(["user"])
    before = C4 store.get(id).value
    doc = C4 store.update(id, r =>
        if r.user_id != claims.sub: raise Abort(403)
        if r.status == "CANCELLED": return NO_CHANGE
        if r.status in ["MATCHING", "REQUEUING"]: raise Abort(409, "busy, retry shortly")
        if r.status not in ["PENDING", "MATCHED", "ACCEPTED", "UNFULFILLED"]: raise Abort(409)
        if any(a.pickedUpAt != null for a in r.allocations): raise Abort(409, "goods already picked up")
        r.status = "CANCELLED"; r.cancelledAt = now; r.releasePending = true   # allocations kept for release
        return r)
    → Q13 finishRelease(id)
    if doc.changed: → Q11 notifyParticipants(before, "REQUEST_CANCELLED")
    return 200
```

### Q9 — Retry unfulfilled request (FR17)
```
ON HTTP POST /requests/{id}/retry
    claims = C5 requireAuth(["user"])
    doc = C4 store.update(id, r =>
        if r.user_id != claims.sub: raise Abort(403)
        if r.status == "PENDING": return NO_CHANGE
        if r.status != "UNFULFILLED": raise Abort(409)
        r.status = "PENDING"; r.matchAttempts = 0; r.matchingSince = now; r.rejected_volunteer_ids = []
        return r)
    if doc.changed: C6 publishRequestCreated(doc.value)   # a failed publish is recovered by Q14 step 1
    return 200
```

### Q10 — View request / volunteer tasks (FR16)
```
ON HTTP GET /requests/{id}
    claims = C5 requireAuth(any)
    return 200 viewOf(C4 store.get(id), claims)

ON HTTP GET /requests                                             # the user's own requests
    claims = C5 requireAuth(["user"])
    res = C4 store.query({ "indexes.collection": "request", "indexes.user_id": claims.sub }, limit = QUERY_LIMIT)
    return 200 { requests: [ viewOf(d, claims) for d in res.docs ], partial: res.partial, truncated: res.truncated }

ON HTTP GET /tasks
    claims = C5 requireAuth(["volunteer"])
    ids = C4 store.get(claims.sub).value.active_request_ids
    return 200 [ viewOf(C4 store.get(i), claims) for i in ids ]      # one single-shard read each

viewOf(doc, claims):
    r = doc.value
    view = r minus [pickup_otp, delivery_otp, otpFailures, otpLockedUntil] + { updatedAt: doc.updatedAt }
    if claims.sub == r.user_id:                      view.delivery_otp = r.delivery_otp
    else if claims.sub == r.assigned_volunteer_id:
        view.pickup_otp = r.pickup_otp
        view.pickups = [ { resource_id, quantity, pickedUpAt, location: res.location,
                           organisation: {name, contact} of res.provider_org_id }
                         for each allocation (res = C4 store.get(a.resource_id)) ]
    else if claims.role == "organisation" and claims.sub owns any resource in r.allocations: pass
    else: raise Abort(403)
    view.volunteer = r.assigned_volunteer_id ? {name, contact} of C4 store.get(r.assigned_volunteer_id) : null
    return view                                      # the apps never read other records
```

### Q11 — notifyParticipants(req, event)
Small helper used by Q8, Q12 and Q14.
```
if req.assigned_volunteer_id: C6 notify("volunteer", req.assigned_volunteer_id, event, {request_id})
for org in distinct provider_org_id of req.allocations (one C4 store.get per resource):
    C6 notify("organisation", org, event, {request_id})
C6 notify("user", req.user_id, event, {request_id})
```

### Q12 — finishRequeue(id)
Completes an unassignment. Also run by Q14 for requests left in `REQUEUING` after a crash.
```
req = C4 store.get(id).value
if req.status != "REQUEUING": return
C9 settleReservations(req)                         # nothing was picked up, so everything is released
doc = C4 store.update(id, r =>
    if r.status != "REQUEUING": return NO_CHANGE
    r.status = "PENDING"
    r.allocations = []; r.assigned_volunteer_id = null; r.volunteerLoad = 0; r.pickup_otp = null
    r.matchedAt = null; r.acceptedAt = null
    return r)
if doc.changed:
    C6 publishRequestCreated(doc.value)            # a failed publish is recovered by Q14 step 1
    → Q11 notifyParticipants(req, "TASK_WITHDRAWN")  # old volunteer + orgs; user learns it is being re-matched
```

### Q13 — finishRelease(id)
Settles reservations of a `CANCELLED` or `COMPLETED` request. Also run by Q14 for leftovers.
```
req = C4 store.get(id).value
if not req.releasePending: return
C9 settleReservations(req, completed = (req.status == "COMPLETED"))
C4 store.update(id, r => { if not r.releasePending: return NO_CHANGE; r.releasePending = false; return r })
```

### Q14 — Maintenance loop (FR18)
Runs in every Request Service replica, every `MAINTENANCE_INTERVAL` with random jitter. All actions are CAS-guarded, so concurrent runs are harmless; notifications are only sent when `changed` is true.
```
find(status, olderThan, extra = {}) =
    C4 store.query({ "indexes.collection": "request", "indexes.status": status,
                     "updatedAt": {$lt: now - olderThan} } + extra, limit = QUERY_LIMIT).docs
    # updatedAt ≥ the transition time, so this is a superset; exact timestamps are checked below

1. Lost publishes:
   for d in find("PENDING", SWEEP_AGE): C6 publishRequestCreated(d.value)
2. Interrupted unassignments:
   for d in find("REQUEUING", SETTLE_AGE): → Q12 finishRequeue(d.key)
3. Acceptance timeout:
   for d in find("MATCHED", ACCEPT_TIMEOUT) where d.value.mode != DIRECT
                                           and d.value.matchedAt < now - ACCEPT_TIMEOUT:
       try → Q3 unassignAndRequeue(d.key, d.value.assigned_volunteer_id, from = ["MATCHED"])
       except Abort: skip
4. Pickup / start timeout (abandonment):
   for d in find("ACCEPTED", PICKUP_TIMEOUT) where d.value.acceptedAt < now - PICKUP_TIMEOUT
                                            and no allocation picked up:
       try → Q3 unassignAndRequeue(d.key, d.value.assigned_volunteer_id, from = ["ACCEPTED"])
       except Abort: skip
5. Overdue delivery:
   for d in find("IN_TRANSIT", DELIVERY_OVERDUE) where d.value.inTransitAt < now - DELIVERY_OVERDUE:
       doc = C4 store.update(d.key, r => { if r.overdue or r.status != "IN_TRANSIT": return NO_CHANGE
                                          r.overdue = true; return r })
       if doc.changed:
           C6 notify("user", r.user_id, "OVERDUE", {request_id})
           C6 notify("volunteer", r.assigned_volunteer_id, "OVERDUE", {request_id})
6. Check-in timeout (DIRECT):
   for d in find("MATCHED", CHECKIN_TIMEOUT) where d.value.mode == DIRECT
                                            and d.value.matchedAt < now - CHECKIN_TIMEOUT:
       doc = C4 store.update(d.key, r => { if r.status != "MATCHED": return NO_CHANGE
                                          r.status = "CANCELLED"; r.cancelledAt = now
                                          r.releasePending = true; return r })
       → Q13 finishRelease(d.key)
       if doc.changed: → Q11 notifyParticipants(d.value, "BOOKING_EXPIRED")
7. Pending settlements:
   for d in C4 store.query({ "indexes.collection": "request", "indexes.releasePending": true,
                             "updatedAt": {$lt: now - SETTLE_AGE} }, limit = QUERY_LIMIT).docs:
       → Q13 finishRelease(d.key)
```

### Q15 — Organisation handover list (FR16)
A reservation stays in `reservations` until the goods are handed over or the beds taken, so the organisation's own resources list every pending handover.
```
ON HTTP GET /handovers
    claims = C5 requireAuth(["organisation"])
    res = C4 store.query({ "indexes.collection": "resource", "indexes.provider_org_id": claims.sub }, limit = QUERY_LIMIT)
    out = []
    for r in res.docs, for (requestId, qty) in r.value.reservations:
        try req = C4 store.get(requestId).value except NotFound: continue
        if req.mode == DIRECT and req.status == "MATCHED":
            out += { kind: CHECKIN, request_id, resource_id: r.key, quantity: qty, ready: true,
                     expiresAt: req.matchedAt + CHECKIN_TIMEOUT }
        if req.mode == DELIVERY and req.status in [MATCHED, ACCEPTED, IN_TRANSIT]:
            v = C4 store.get(req.assigned_volunteer_id).value
            out += { kind: PICKUP, request_id, resource_id: r.key, quantity: qty,
                     ready: req.status != "MATCHED", volunteer: {v.name, v.contact} }   # never an OTP
    return 200 { handovers: out sorted by matchedAt, partial: res.partial, truncated: res.truncated }

ON HTTP GET /handovers/history                                  # done handovers, newest first (≤ 100)
    claims = C5 requireAuth(["organisation"])
    for each resource of claims.sub, for e in r.value.handover_log:
        req = C4 store.get(e.request_id).value
        out += { kind, request_id, resource_id, quantity: e.quantity, at: e.at, status: req.status,
                 volunteer: {name, contact} (pickups) }
    return 200 { handovers: out sorted by at desc, partial, truncated }

ON HTTP GET /tasks/history                                      # the volunteer's ended tasks
    claims = C5 requireAuth(["volunteer"])
    return 200 [ viewOf(C4 store.get(i), claims) for i in C4 store.get(claims.sub).value.past_request_ids ]
```
`handover_log` is appended by C8 consumeReservation, and `past_request_ids` by releaseVolunteer when C9 runs for a cancelled or completed request the volunteer had accepted. Each is written in the same update that removes the reservation marker, so it is recorded exactly once.

---

## 4. Matching Service

### M1 — Startup
```
on start:
    C6 mq.connect([requests.exchange, matching.requests, matching.retry.30s, matching.retry.2m,
                   matching.retry.5m, matching.dead, notification.exchange])   # all in definitions.json
    channel.basicQos(prefetch = 10)
    consume matching.requests with manual ack → M2
```

### M2 — Consumer wrapper (FR05 error handling)
```
ON QUEUE matching.requests (msg)
    C11 set context cid = msg.correlation_id
    if msg.body is not valid JSON or has no request_id:
        PUBLISH default ["matching.dead"] msg.body ; ack ; return    # can never succeed: park it at once
    try:
        → M3 processRequest(msg.body)
        ack
    except Unavailable, PublishFailed:   → M10 requeueLater(msg, countError = false)   # transient
    except any error e:
        log("error", "matching failed", {request_id: msg.body.request_id, error: e})
        → M10 requeueLater(msg, countError = true)
```

### M3 — processRequest(body)  (FR05 main flow)
```
try doc = C4 store.get(body.request_id) except NotFound: return
req = doc.value
switch req.status:
    "PENDING":
        plan = buildPlan(req)
        if plan == null: → M8 handleNoMatch(req.request_id, expected = "PENDING"); return
        try:
            req = C4 store.update(req.request_id, r =>             # record the intent
                if r.status != "PENDING": raise Abort(409, "superseded")
                r.status = "MATCHING"
                r.allocations = plan.allocations
                r.assigned_volunteer_id = plan.volunteerId
                r.volunteerLoad = plan.load
                r.pickup_otp = r.mode == DELIVERY ? C7 genOtp() : null
                return r).value
        except Abort("superseded"): return                         # cancelled, or another consumer has it
    "MATCHING":
        pass                                                      # resume a crashed attempt with the recorded plan
    otherwise:
        return                                                    # duplicate or stale message

if not → M7 reserveAll(req):
    → M8 handleNoMatch(req.request_id, expected = "MATCHING"); return

doc = C4 store.update(req.request_id, r =>
    if r.status != "MATCHING": return NO_CHANGE
    r.status = "MATCHED"; r.matchedAt = now
    return r)
if doc.changed: → M9 publishMatchNotifications(doc.value)   # best-effort: a failure is logged, never retried

buildPlan(req) -> {allocations, volunteerId, load} | null
    cfg = TYPE_CONFIG[req.type]
    allocations = [] ; resourceDocs = {}
    if req.mode in [DELIVERY, DIRECT]:
        resources = → M4 findResources(req)
        allocations = → M5 allocate(req, resources)       or return null
        resourceDocs = { r.key: r.value for r in resources }
    if req.mode == DIRECT:
        return { allocations, volunteerId: null, load: 0 }
    load = req.mode == DELIVERY ? req.quantityRequired × cfg.loadPerUnit : null   # SERVICE: set below
    v = → M6 findVolunteer(req, allocations, resourceDocs, load)   or return null
    return { allocations, volunteerId: v.key, load: load ?? v.value.totalCapacity }
```

### M4 — findResources(req)
```
k     = C7 scheduleFor(req.matchAttempts).ring        # widens 1 → 2 → 3 as attempts grow
inner = C1 geo.ring(req.location.geoCell, k)
outer = C1 geo.ring(req.location.geoCell, k + 1)       # mobile resources search one ring further
base  = { "indexes.collection": "resource", "indexes.type": req.type,
          "indexes.status": "AVAILABLE", "indexes.quantityAvailable": {$gt: 0} }

near = C4 store.query(base + { "indexes.geoCell": {$in: inner} }, limit = QUERY_LIMIT)
far  = C4 store.query(base + { "indexes.geoCell": {$in: outer − inner} }, limit = QUERY_LIMIT)
if near.truncated or far.truncated or near.partial or far.partial:
    log("warn", "resource search incomplete", {request_id, truncated, partial})
candidates = near.docs + [d for d in far.docs if d.value.is_mobile]
return sort candidates by C1 distanceKm(req.location, d.value.location)
```

### M5 — allocate(req, resources) → allocations | null
```
if req.mode == DIRECT:                                   # one shelter must take the whole party
    r = first d in resources where d.value.quantityAvailable >= req.quantityRequired
    return r ? [{ resource_id: r.key, quantity: req.quantityRequired, pickedUpAt: null }] : null

remaining = req.quantityRequired ; allocations = []      # DELIVERY: nearest-first greedy
for d in resources:
    if len(allocations) == MAX_ALLOCATIONS or remaining == 0: break
    take = min(d.value.quantityAvailable, remaining)
    allocations.append({ resource_id: d.key, quantity: take, pickedUpAt: null })
    remaining -= take
return remaining == 0 ? allocations : null
```

### M6 — findVolunteer(req, allocations, resourceDocs, load) → volunteerDoc | null
```
anchor = req.mode == DELIVERY ? resourceDocs[allocations[0].resource_id].location   # first pickup
                              : req.location                                         # SERVICE: the user
filter = { "indexes.collection": "volunteer", "indexes.status": "AVAILABLE",
           "indexes.geoCell": {$in: C1 geo.ring(anchor.geoCell, C7 scheduleFor(req.matchAttempts).ring)} }
if req.mode == DELIVERY: filter += { "indexes.currentCapacity": {$gte: load} }
if req.mode == SERVICE:  filter += { "indexes.transportSeats": {$gte: req.quantityRequired} }

res = C4 store.query(filter, limit = QUERY_LIMIT)
if res.truncated or res.partial: log("warn", "volunteer search incomplete", {...})
vols = [v for v in res.docs
          if v.key not in req.rejected_volunteer_ids
          and not stale(v.value)
          and (req.mode != SERVICE or v.value.currentCapacity == v.value.totalCapacity)]   # idle drivers only
if vols empty: return null
return argmin(vols, v => C1 distanceKm(anchor, v.value.current_location ?? v.value.location))

stale(v) = v.current_location != null and v.current_location.reportedAt < now - LOCATION_STALE
```

### M7 — reserveAll(req) → bool  (saga forward steps)
```
try:
    for a in req.allocations:
        C8 reserveResource(a.resource_id, req.request_id, a.quantity)
    if req.assigned_volunteer_id:
        C8 reserveVolunteer(req.assigned_volunteer_id, req.request_id, req.volunteerLoad)
    return true
except Abort(409):                       # someone else took the stock or capacity first
    return false
```

### M8 — handleNoMatch(id, expected)  (compensation + retry)
```
req = C4 store.get(id).value
if req.status != expected: return              # moved on (cancelled, or another consumer has it): not ours
C9 settleReservations(req)                     # MATCHING: releases what M7 reserved; PENDING: no-op
doc = C4 store.update(id, r =>
    if r.status != expected: return NO_CHANGE
    r.allocations = []; r.assigned_volunteer_id = null; r.volunteerLoad = 0; r.pickup_otp = null
    r.matchAttempts += 1
    r.status = now - r.matchingSince >= MATCH_WINDOW ? "UNFULFILLED" : "PENDING"
    return r)
if not doc.changed: return
r = doc.value
if r.status == "PENDING":
    s = C7 scheduleFor(r.matchAttempts)
    PUBLISH default [s.retryQueue] {request_id: id, type: r.type, geoCell: r.location.geoCell}
    # comes back after that queue's TTL; a publish failure propagates to M2 → M10 (message requeued)
    if s.ring > C7 scheduleFor(r.matchAttempts - 1).ring:
        C6 notify("user", r.user_id, "SEARCH_WIDENED", {request_id: id, approxKm: 5 × (2 × s.ring + 1)})
else:
    C6 notify("user", r.user_id, "UNFULFILLED", {request_id: id})
```

### M9 — publishMatchNotifications(req)  (FR06 step 2)
```
resources = { a.resource_id: C4 store.get(a.resource_id).value for a in req.allocations }
switch req.mode:
  DELIVERY:
    vol = C4 store.get(req.assigned_volunteer_id).value
    C6 notify("volunteer", vol.volunteer_id, "TASK_ASSIGNED", {
        request_id, mode, dropoff: req.location, load: req.volunteerLoad, pickup_otp: req.pickup_otp,
        pickups: [{resource_id, location: resources[id].location, quantity} for each allocation] })
    for each distinct org in resources[*].provider_org_id:
        C6 notify("organisation", org, "PICKUP_SCHEDULED",
                  { request_id, allocations of this org, volunteer: {name, contact} })   # no OTP
    C6 notify("user", req.user_id, "MATCHED", { request_id, volunteer: {name, contact} })
  SERVICE:
    vol = C4 store.get(req.assigned_volunteer_id).value
    C6 notify("volunteer", vol.volunteer_id, "TASK_ASSIGNED",
              { request_id, mode, pickup: req.location, destination: req.destination,
                seats: req.quantityRequired })
    C6 notify("user", req.user_id, "MATCHED", { request_id, volunteer: {name, contact} })
  DIRECT:
    r = resources[req.allocations[0].resource_id]
    C6 notify("organisation", r.provider_org_id, "BOOKING_HELD", { request_id, beds: req.quantityRequired })
    C6 notify("user", req.user_id, "MATCHED", { request_id, shelter: {location: r.location} })
```

### M10 — requeueLater(msg, countError)
```
errors = (msg.headers["x-errors"] ?? 0) + (countError ? 1 : 0)
try:
    if errors >= MAX_MESSAGE_ERRORS:
        PUBLISH default ["matching.dead"] msg.body  headers {x-errors: errors, x-last-error}
    else:
        PUBLISH default ["matching.retry.30s"] msg.body headers {x-errors: errors}   # back after 30 s
    ack
except PublishFailed:
    nack(requeue = true)                    # never ack a message we could not hand on
```

---

## 5. Notification Service

### N1 — Startup
```
on start:
    podId = env HOSTNAME
    localConns  = Map<recipientKey, Set<SSEStream>>    # "volunteer.<id>"
    trackConns  = Map<requestId, Set<SSEStream>>
    C6 mq.connect([notification.exchange, notification.push, live_tracking.exchange],
                  onRecover = rebuildBindings)
    rebuildBindings()

rebuildBindings():                                   # at start, and after every broker reconnect
    declare exclusive auto-delete queues  notif.{podId}  and  track.{podId}     # the only self-declared entities
    for rk in localConns.keys:   queueBind(notif.{podId}, "notification.exchange", "notify." + rk)
    for rid in trackConns.keys:  queueBind(track.{podId}, "live_tracking.exchange", "tracking." + rid)
    consume notif.{podId}     → N3
    consume track.{podId}     → N6 frame handler (auto-ack)
    consume notification.push → N4   (competing consumers across replicas)
    for s in all streams in localConns: s.write("event: resync\ndata: {}\n\n")   # events may have been missed
```
Exclusive queues disappear when the broker connection drops, so after an outage they are re-declared and every open connection's bindings are restored. While the broker is down, SSE connections stay open but receive nothing except keep-alives.

### N2 — SSE event stream (FR06)
```
ON HTTP GET /events?ticket=   (Accept: text/event-stream)
    claims = C5 requireStreamAuth(req, "events", any)
    rk = "{claims.role}.{claims.sub}"
    localConns[rk].add(stream)
    if size(localConns[rk]) == 1:
        queueBind(notif.{podId}, "notification.exchange", "notify." + rk)
    stream.write("event: resync\ndata: {}\n\n")     # client re-reads state via Q10 (GET /tasks, /requests/{id})
    every 15s: stream.write(": keep-alive")
    on stream close:
        localConns[rk].remove(stream)
        if localConns[rk] is empty: queueUnbind(notif.{podId}, "notification.exchange", "notify." + rk)
```

### N3 — deliverEvent
```
ON QUEUE notif.{podId} (msg)
    rk = "{msg.recipientType}.{msg.recipientId}"
    if localConns[rk] non-empty:
        for s in localConns[rk]:     # one event name, so clients need not know every event type
            s.write("event: notification\ndata: {json({event: msg.event, payload: msg.payload, at: msg.at})}\n\n")
    else:
        try PUBLISH default ["notification.push"] msg  # client disconnected between routing and delivery
        except PublishFailed: log("warn", "push fallback dropped", {...})
    ack
```

### N4 — Push fallback worker
```
ON QUEUE notification.push (msg)
    try account = C4 store.get(msg.recipientId).value  except NotFound: ack; return
    if account.pushToken:
        PushProvider.send(account.pushToken, title(msg.event), msg.payload minus OTP fields)
    ack            # provider errors are logged and dropped (best-effort channel; state is in Q10)
```

### N5 — Volunteer GPS WebSocket (FR09 steps 1–2)
```
ON WS /tracking/ws?ticket=
    claims = C5 requireStreamAuth(req, "gps", ["volunteer"])
    active = set(C4 store.get(claims.sub).value.active_request_ids)
    on frame {request_id?, lat, lng}:
        if request_id:
            if request_id not in active:
                active = set(C4 store.get(claims.sub).value.active_request_ids)   # refresh once
            if request_id in active and mq.up:                # frames are simply dropped during a broker outage
                PUBLISH live_tracking.exchange ["tracking.{request_id}"]
                        {volunteer_id: claims.sub, request_id, lat, lng, at: now}  (persistent = false, no confirm)
        → N7 maybeSnapshot(claims.sub, lat, lng)        # task frames and idle on-duty pings alike
```

### N6 — User live-tracking stream (FR09 steps 3–4)
```
ON HTTP GET /tracking/{request_id}/stream?ticket=   (SSE)
    claims = C5 requireStreamAuth(req, "tracking:" + request_id, ["user"])
    if C4 store.get(request_id).value.user_id != claims.sub: raise Abort(403)
    trackConns[request_id].add(stream)
    if size == 1: queueBind(track.{podId}, "live_tracking.exchange", "tracking.{request_id}")
    on close: remove; if empty: queueUnbind(...)

ON QUEUE track.{podId} (frame)                       # auto-ack, transient
    for s in trackConns[frame.request_id]: s.write("data: {lat, lng, at}\n\n")
```

### N7 — maybeSnapshot(volunteerId, lat, lng)  (FR09 step 5)
```
if now - lastSnapshot[volunteerId] < SNAPSHOT_INTERVAL: return
lastSnapshot[volunteerId] = now
async C4 store.update(volunteerId, v =>
    v.current_location = { lat, lng, geoCell: C1 geo.encode(lat, lng), reportedAt: now }
    return v)                                       # C3 moves indexes.geoCell to the new cell
```
`lastSnapshot` is per replica. A volunteer's WebSocket stays on one replica, so the throttle holds.

### N8 — Issue stream ticket (FR06, stream authentication)
```
ON HTTP POST /events/ticket {scope}
    claims = C5 requireAuth(any)                                   # normal JWT in the header
    switch scope:
        "events":               pass                                # any role
        "gps":                  if claims.role != "volunteer": raise Abort(403)
        "tracking:{requestId}": if claims.role != "user": raise Abort(403)
                                if C4 store.get(requestId).value.user_id != claims.sub: raise Abort(403)
        otherwise:              raise Abort(400)
    return 200 { ticket: C5 issueStreamTicket(claims, scope), expiresIn: STREAM_TICKET_TTL }
```
The client then opens `GET /events?ticket=…`, `GET /tracking/{id}/stream?ticket=…` or `WS /tracking/ws?ticket=…`. A ticket is only checked when the connection opens. If a stream drops, the client asks for a new ticket and reconnects; a browser's automatic `EventSource` retry with the old URL gets `401`, which is the client's cue to do that. Ingress access logs for these paths omit the query string, so tickets are not logged.

Tickets live here, next to the streams they open: the scopes only mean something to this service, and request ownership is checked when the ticket is issued (N6 checks it again when the stream opens). Any service could sign one, since the JWT secret is shared (C5).

---

## 6. Coordinator Service

### K1 — Registry, shard state & startup
```
registry = Map<nodeId, { shardId, address, role: PRIMARY|REPLICA,
                         state: PENDING|SYNCING|ACTIVE|DOWN,
                         lastSeen, term, consistentUpTo }>
shards   = [ { primary: nodeId|null, term: int, lastAckTerm: int|null, election: {openedAt}|null } × SHARD_COUNT ]
lock     = one reentrant mutex. Every K function updates registry/shards only while holding it,
           and never holds it across a network call.

middleware on every /internal/* route: header X-Internal-Token must equal env INTERNAL_TOKEN, else 401

persisted = STATE_FILE (JSON) holding each shard's {term, lastAckTerm}: the only state that cannot be
            rebuilt from re-registrations. Rewritten (temp file + fsync + rename) whenever either rises;
            K9 does not acknowledge a write until its lastAckTerm is saved. Needs a persistent volume.

on start:
    saved = read STATE_FILE (missing → empty; corrupt → refuse to start)
    for s in 0..SHARD_COUNT-1: shards[s] = {primary: null, term: saved[s].term ?? 0,
                                            lastAckTerm: saved[s].lastAckTerm ?? null}; K6 openElection(s)
    start K4 failure detector (every HEARTBEAT_INTERVAL)
    start election ticker (every 1 s): for s with an open election → K6 tryCloseElection(s)
```

### K2 — Node registration (FR11)
```
ON HTTP POST /internal/nodes/register {nodeId, shardId, address, term, consistentUpTo}
    with lock:
        s = shards[shardId]
        if registry[nodeId] exists: K5 markDown(registry[nodeId])  # restarted before being detected:
                                                                   # it may have missed writes (primary or not)
        registry[nodeId] = { shardId, address, lastSeen: now, term, consistentUpTo,
                             role: REPLICA, state: PENDING }
        if s.primary == null:
            if s.election == null: K6 openElection(shardId)
            return 200 { role: "REPLICA", state: "PENDING" }      # waits to be elected or synced
    async → K10 syncNode(nodeId)
    return 200 { role: "REPLICA", state: "PENDING" }
```

### K3 — Heartbeat (FR11)
```
ON HTTP POST /internal/nodes/heartbeat {nodeId, term, consistentUpTo}
    with lock:
        n = registry[nodeId]
        if n == null or n.state == DOWN: return 404           # unknown or declared dead → re-register + resync
        n.lastSeen = now ; n.term = term ; n.consistentUpTo = consistentUpTo
        return 200 { role: n.role, state: n.state }
```

### K4 — Failure detector
```
every HEARTBEAT_INTERVAL:
    with lock:
        for n in registry where n.state != DOWN:
            if now - n.lastSeen > MISSED_HEARTBEATS × HEARTBEAT_INTERVAL: → K5 markDown(n)
```

### K5 — markDown / promote (FR11 step 4, FR13 step 6)
```
markDown(n):                                   # caller holds lock
    if n.state == DOWN: return
    wasActive = (n.state == ACTIVE)
    n.state = DOWN
    s = shards[n.shardId]
    if wasActive: s.term += 1                  # writes acked from now on carry a term n does not have
    if s.primary == n.id:
        s.primary = null
        cands = [r for r in registry if r.shardId == n.shardId and r.state == ACTIVE]
        if cands: promote(argmax(cands, consistentUpTo))   # ACTIVE replicas hold every acked write
        else:     → K6 openElection(n.shardId)

promote(p):                                    # caller holds lock
    s = shards[p.shardId]
    p.role = PRIMARY ; p.state = ACTIVE ; s.primary = p.id ; s.term += 1
```

### K6 — Elections (FR11 step 2)
```
openElection(sid):                             # caller holds lock
    shards[sid].primary = null ; shards[sid].election = { openedAt: now }

tryCloseElection(sid):
    with lock:
        s = shards[sid]
        cands = [n for n in registry if n.shardId == sid and n.state == PENDING
                 and now - n.lastSeen < MISSED_HEARTBEATS × HEARTBEAT_INTERVAL]
        if cands empty: return
        allIn    = len(cands) == NODES_PER_SHARD
        timedOut = now - s.election.openedAt >= ELECTION_TIMEOUT
        if not (allIn or timedOut): return
        required = s.lastAckTerm ?? max(c.term for c in cands)   # unknown after a Coordinator restart
        eligible = [c for c in cands if c.term >= required]
        if eligible empty:
            log("critical", "shard waiting for an up-to-date node", {sid, required})
            return                                               # shard keeps answering 503
        p = argmax(eligible, (term, consistentUpTo))
        → closeWith(sid, p, cands)

closeWith(sid, p, cands):                      # caller holds lock
    s = shards[sid]
    s.election = null
    s.term = max(s.term, max(c.term for c in cands))
    promote(p)
    s.lastAckTerm = s.lastAckTerm ?? p.term
    async HTTP POST p.address/internal/admin/term {term: s.term}    # best-effort; writes also carry it
    for c in cands − {p}: async → K10 syncNode(c.id)

ON HTTP POST /internal/admin/force-elect/{sid}       # operator escape hatch (internal token required)
    with lock:
        cands = PENDING, recently-seen nodes of sid ; if empty: return 409
        log("warn", "forced election: acknowledged writes may be lost", {sid})
        → closeWith(sid, argmax(cands, (term, consistentUpTo)), cands)
    return 200
```

### K7 — shardFor(key)
```
(_, token) = C2 parseKey(key)
return crc32(utf8(token)) mod SHARD_COUNT
# token = homeCell (resource, organisation), ID prefix (request, volunteer, user) or email-hash prefix (email);
# the Coordinator never needs to know which
```

### K8 — Routed read (FR12)
```
ON HTTP GET /internal/data/{key}
    sid = K7 shardFor(key)
    with lock: nodes = [primary of sid] + [ACTIVE replicas of sid]      # never PENDING / SYNCING / DOWN
    if nodes empty: return 503
    for n in nodes:
        try: return HTTP GET n.address/internal/data/{key}               # 200 or 404 passed through
        except ConnectionError: with lock: K5 markDown(n)
    return 503
```

### K9 — Routed, replicated write (FR12, FR13)
```
ON HTTP PUT /internal/data/{key} {value, indexes, expectedVersion}
ON HTTP DELETE /internal/data/{key}?expectedVersion=v       # sent to the primary as a cas tombstone write
    sid = K7 shardFor(key)
    with lock:
        s = shards[sid] ; p = registry[s.primary]   or return 503
        term = s.term
        reps = [r of sid where r.role == REPLICA and r.state in [ACTIVE, SYNCING]]
    try:
        resp = HTTP PUT p.address/internal/data/{key}  X-Write-Mode: cas, X-Term: term  body {...}
    except ConnectionError:
        with lock: K5 markDown(p)
        return 503                                     # C4 backs off and retries against the new primary
    if resp.status != 200: return resp                 # 409 conflict etc.
    doc = resp.body

    failed = [r for r in reps (in parallel) if HTTP PUT r.address/internal/data/{key}
                X-Write-Mode: replicate, X-Term: term, body doc   fails]
    while failed non-empty:                            # make the survivors hold a term the failed ones lack
        with lock:
            for r in failed: K5 markDown(r)            # raises s.term if r was ACTIVE
            term = s.term
            survivors = [p] + [ACTIVE replicas of sid]
        failed = []
        for n in survivors:
            try: HTTP POST n.address/internal/admin/term {term}
            except error:
                if n == p: with lock: K5 markDown(p); return 503    # not acknowledged
                failed.append(n)
    with lock: s.lastAckTerm = max(s.lastAckTerm ?? 0, term)
    return 200 doc
```

### K10 — syncNode(nodeId)  (FR14)
```
with lock:
    n = registry[nodeId] ; s = shards[n.shardId]
    if s.primary == null or n.state == DOWN: return       # an election will handle it
    p = registry[s.primary]
wipe  = n.consistentUpTo == null or n.consistentUpTo < now - TOMBSTONE_TTL
since = wipe ? EPOCH : n.consistentUpTo - SYNC_OVERLAP
try:
    HTTP POST n.address/internal/admin/sync-state {action: "begin", wipe}   # node freezes consistentUpTo
    with lock: n.state = SYNCING                     # from now on n receives replicated writes (K9)

    # 1) copy everything the primary changed in the window (paged NDJSON stream)
    seen = {}
    for doc in HTTP GET p.address/internal/sync?since={since}:
        HTTP PUT n.address/internal/data/{doc.key}  X-Write-Mode: replicate  body doc
        seen.add(doc.key)
    # 2) repair keys the node changed in the window that the primary does not have in that form
    if not wipe:
        for (key, version) in HTTP GET n.address/internal/sync?since={since}&keysOnly=true:
            if key in seen: continue
            pdoc = HTTP GET p.address/internal/data/{key}?raw=true          # null if absent
            HTTP PUT n.address/internal/data/{key}  X-Write-Mode: repair
                     body { doc: pdoc, expectedVersion: version }          # pdoc null → hard delete
    # 3) done
    with lock: term = s.term
    HTTP POST n.address/internal/admin/sync-state {action: "complete", term}
    with lock:
        if n.state == SYNCING: n.state = ACTIVE ; n.term = term
except error:
    with lock: K5 markDown(n)       # node gets 404 on its next heartbeat → re-registers → sync restarts
```

### K11 — Scatter-gather query (FR15)
```
ON HTTP POST /internal/query {filter, limit}
    targets = filter pins "indexes.homeCell" (resource/organisation queries only)
              ? { crc32(c) mod SHARD_COUNT for c in those cells } : all shards
    results = parallel for sid in targets:
        with lock: nodes = [primary of sid] + [ACTIVE replicas of sid]
        first successful HTTP POST n.address/internal/query {filter, limit} among nodes, else MISSING
    ok = [r for r in results if r != MISSING]
    return 200 { docs: concat(ok),
                 partial:   any(r == MISSING for r in results),
                 truncated: any(len(r) == limit for r in ok) }
```

---

## 7. Storage Node Agent (sidecar next to `mongod`)

All endpoints require `X-Internal-Token`. Every Mongo write below uses `writeConcern {w: 1, j: true}`.

### D1 — Lifecycle & freshness
```
on start:
    connect mongod at localhost (journaling on)
    ensure Mongo indexes on records: {indexes.collection, indexes.geoCell}, {indexes.collection, indexes.status},
        {indexes.collection, indexes.type, indexes.status}, {indexes.releasePending}, {updatedAt}, {deleted, updatedAt}
    meta = _meta.findOne("node") ?? _meta.insert({_id: "node", term: 0, syncing: false, consistentUpTo: null})
    shardId = env SHARD_ID ; nodeId = env HOSTNAME ; address = "{HOSTNAME}.{svc}:{port}"
    register()
    every HEARTBEAT_INTERVAL:
        resp = HTTP POST coordinator /internal/nodes/heartbeat {nodeId} + freshness()
        if resp == 404: register()

register(): loop with backoff until 200:
    HTTP POST coordinator /internal/nodes/register {nodeId, shardId, address} + freshness()

freshness():
    m = _meta.findOne("node")
    return { term: m.term, consistentUpTo: m.syncing ? m.consistentUpTo : maxUpdatedAt() }

maxUpdatedAt(): records.find().sort(updatedAt: -1).limit(1).updatedAt ?? null
```

### D2 — Write handler
```
ON HTTP PUT /internal/data/{key}   headers X-Write-Mode, X-Term
  t = header X-Term
  if t != null:                                              # persist a newer term before the data
      _meta.updateOne({_id: "node", syncing: false, term: {$lt: t}}, {$set: {term: t}})

  switch X-Write-Mode:
    "cas":     {value, indexes, expectedVersion, deleted?}
        if expectedVersion == 0:
            try insertOne({_id: key, value, indexes, deleted: false, version: 1, updatedAt: now})
            except duplicate key:
                doc = findOneAndUpdate({_id: key, deleted: true},                    # recreate over tombstone
                        {$set: {value, indexes, deleted: false, updatedAt: now}, $inc: {version: 1}}, returnNew)
                if doc == null: return 409
        else:
            doc = findOneAndUpdate({_id: key, version: expectedVersion},
                                   {$set: {value, indexes, deleted: deleted ?? false, updatedAt: now},
                                    $inc: {version: 1}}, returnNew)
            if doc == null: return 409
        return 200 doc

    "replicate": doc                                         # from the Coordinator, primary lineage
        replaceOne({_id: key, version: {$lte: doc.version}}, doc, upsert = true)
            (duplicate key error ⇒ stored version is newer ⇒ ignore)
        return 200
        # `$lte` (not `$lt`) lets a primary copy overwrite a same-version divergent copy

    "repair": {doc | null, expectedVersion}                  # only from K10
        if doc == null: deleteOne({_id: key, version: expectedVersion})
        else:           replaceOne({_id: key, version: expectedVersion}, doc)
        return 200     # no match ⇒ a newer replicated write already landed; nothing to do
```

### D3 — Read handler
```
ON HTTP GET /internal/data/{key}?raw=
    doc = records.findOne({_id: key})
    if doc == null: return 404
    if doc.deleted and not raw: return 404
    return 200 doc
```

### D4 — Query handler
```
ON HTTP POST /internal/query {filter, limit}
    allow only keys "indexes.*" and "updatedAt"; operators eq, $in, $gt, $gte, $lt
    return 200 records.find(filter + {deleted: {$ne: true}}).limit(limit)
```

### D5 — Sync stream
```
ON HTTP GET /internal/sync?since=&keysOnly=
    cursor = records.find({updatedAt: {$gte: since}}).sort({updatedAt: 1})     # includes tombstones
    stream each doc (or {key, version} when keysOnly) as NDJSON
    on error mid-stream: abort the connection    # a cleanly ended response would look complete
```

### D6 — Admin endpoints (called by the Coordinator only)
```
ON HTTP POST /internal/admin/term {term}
    _meta.updateOne({_id: "node", syncing: false, term: {$lt: term}}, {$set: {term}})
    return 200

ON HTTP POST /internal/admin/sync-state {action, wipe?, term?}
    switch action:
      "begin":
          if wipe:
              # flag first: a crash mid-delete must not leave leftovers that look up to date
              _meta.updateOne({_id: "node"}, {$set: {syncing: true, consistentUpTo: null}})
              records.deleteMany({})
          else:
              # freeze only if not already syncing: a crash mid-sync keeps the older, safe value
              _meta.updateOne({_id: "node", syncing: false},
                              {$set: {syncing: true, consistentUpTo: maxUpdatedAt()}})
      "complete":
          _meta.updateOne({_id: "node"}, {$set: {syncing: false, consistentUpTo: null}, $max: {term}})
    return 200
```

### D7 — Tombstone purge
```
every 1 h: records.deleteMany({deleted: true, updatedAt: {$lt: now - TOMBSTONE_TTL}})
```
A node whose `consistentUpTo` is older than `TOMBSTONE_TTL` is wiped and fully re-copied by K10, so a purged deletion can never be missed by a sync.

---

## 8. End-to-End Traces

### 8.1 Happy path (`DELIVERY`)

| # | Actor → Target | Via | Functionality |
|---|---|---|---|
| 1 | User → Request Service | HTTP `POST /requests` | Q1 |
| 2 | Request Service → Coordinator → shard primary → replica | HTTP `PUT /internal/data` | C4 → K9 → D2 |
| 3 | Request Service → RabbitMQ | `requests.exchange` / `request.created` | C6 |
| 4 | RabbitMQ → Matching Service | `matching.requests` | M2 → M3 |
| 5 | Matching → Coordinator → all shards | HTTP `POST /internal/query` (resources, then volunteers) | M4, M6 → K11 → D4 |
| 6 | Matching → Coordinator | CAS writes: request `MATCHING`, resources, volunteer, request `MATCHED` | M3, M7 → C8 → K9 |
| 7 | Matching → RabbitMQ → Notification replica → Volunteer / Orgs / User | `notification.exchange` → SSE | M9 → N3 |
| 8 | Volunteer → Request Service | HTTP `POST /requests/{id}/respond` ACCEPT | Q2 |
| 9 | Volunteer app → Notification → RabbitMQ → Notification → User | WS → `live_tracking.exchange` → SSE | N5 → N6 |
| 10 | Organisation → Request Service | HTTP `POST /requests/{id}/pickup` | Q4 |
| 11 | Volunteer → Request Service | HTTP `POST /requests/{id}/deliver` | Q6 → Q13 |

`DIRECT` skips steps 8–11 and ends with the shelter's `POST /requests/{id}/checkin` (Q7). `SERVICE` skips step 10 and uses `POST /requests/{id}/start` (Q5).

### 8.2 Failure traces

| Scenario | What happens |
|---|---|
| Replica of shard 1 killed | Its heartbeats stop. Within 15 s, K4 marks it `DOWN` (term +1); a write that hits it first marks it down via K9, which pushes the new term to the primary before acking. Writes continue on the primary. Pod restarts → D1 registers → K2 → K10 syncs it → `ACTIVE`. |
| Primary of shard 1 killed | K4 (or K8/K9 on a connection error) → K5 promotes the `ACTIVE` replica. Writes return 503 for at most the detection window, and C4 retries them. Old primary restarts → rejoins as a replica via K10, and its unacknowledged writes are repaired away. |
| Replica down, then primary down | When the replica went down, the term was raised and persisted on the primary. Now the primary is down too: K6 opens an election. If the stale replica registers alone, its term is below `lastAckTerm`, so it is not elected and the shard returns 503. When the old primary returns, it is elected and the replica syncs from it. An operator can `force-elect` instead, accepting the loss. |
| Volunteer goes silent after accepting | Q14 step 4 unassigns after `PICKUP_TIMEOUT` (Q3 → Q12), releasing the stock and capacity, and re-matches the request. |
| Matching pod crashes mid-saga | The message is not acked, so RabbitMQ redelivers it. M3 sees `MATCHING` and resumes; reservations are idempotent. |
| Coordinator pod restarted | The registry is empty and every shard opens an election. Nodes get 404 on heartbeat and re-register; each election closes once both nodes are in (or after 60 s), picking the highest (`term`, `consistentUpTo`). The other node syncs, usually with an empty window. |
