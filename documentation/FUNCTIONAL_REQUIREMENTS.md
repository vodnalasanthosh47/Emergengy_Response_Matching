# Functional Requirements Document

This document outlines the core functional requirements (FRs) for the distributed emergency resource matching system. Storage keys and per-collection sharding (geohash for resources and organisations, ID hash for requests, volunteers and users), `homeCell`/`geoCell` semantics, index fields, fulfilment modes and status values are defined in `SCHEMA.md`. The step-by-step logic for each FR is in `IMPLEMENTATION_PLAN.md`.

## Cross-Cutting Rules
*   **Fulfilment modes:** Every request is `DELIVERY` (goods picked up and delivered by a volunteer), `DIRECT` (beds reserved at a shelter the user goes to), or `SERVICE` (a volunteer with a vehicle transports the user), as fixed by its `type` (`SCHEMA.md`).
*   **Authentication:** JWTs carry the account ID, role and `tokenVersion`. Services reject tokens whose `tokenVersion` is older than the account's (checked against a cache refreshed every 60 s), so a password change revokes old tokens.
*   **Stream authentication:** Browsers cannot set an `Authorization` header on SSE (`EventSource`) or WebSocket connections. Streams therefore also accept a short-lived **stream ticket** in the URL (`?ticket=…`; FR06, stream ticket). A ticket is a signed token valid for 30 s and for one scope only (`events`, `tracking:{request_id}` or `gps`); it cannot be used as a login token. Native apps may keep sending the header instead. Tickets are checked only when a connection opens; after a drop, the client gets a new ticket and reconnects. Ingress logs omit query strings on stream paths.
*   **OTP verification:** All OTP checks use a constant-time compare. After 5 wrong attempts on a request, OTP verification for that request is locked for 15 minutes (`429`). NGINX also rate-limits the OTP endpoints.
*   **Idempotency:** Every state change is a conditional write (`expectedVersion`) whose mutation first checks whether its effect is already present. Retries and duplicate messages are therefore harmless, and side effects such as notifications are only emitted by the writer whose write actually changed the state.
*   **Correlation:** Every external request gets an `X-Request-Id` at the ingress. It is propagated on internal HTTP calls and as the AMQP `correlation_id`, and included in every log line.

## FR01: Account Registration & Authentication
*   **Input (register):** User Type (User/Volunteer/Organisation), Personal/Org Details (Name, Email, Contact, Password), an address (lat, lng) for every account (shown by name in the apps; changeable later through FR02), and for volunteers `totalCapacity` (kg) and `transportSeats`. For volunteers the address is their base, used until the app reports their position. A request carries its own location, which the user can set to their address with one tap.
*   **Input (login):** Email, Password.
*   **Output:** 201 Created (register) / 200 OK (login), Auth Token, Unique ID (`user_id`, `volunteer_id`, or `org_id`).
*   **Steps involved (register):**
    1. Validate input payload based on User Type.
    2. *Sub-function:* Generate the geohash (precision 5) from `lat`/`lng`; it becomes the initial `geoCell`. For organisations it is also the immutable `homeCell` used for sharding.
    3. *Sub-function:* Claim the email atomically by creating the `email:{hash}` claim record (`SCHEMA.md` §6) with `expectedVersion = 0`. If the claim already exists, return `409`, unless it is stale and its account was never created, in which case take the claim over.
    4. Generate the ID: `organisation:{homeCell}:{uuid}` (geohash sharded), or `{user|volunteer}:{uuid[0:8]}:{uuid}` (ID-hash sharded), hash the password into `passwordHash`, set `tokenVersion = 1`, and build the wrapper document (e.g., `indexes.collection = "volunteer"`). Volunteers start with `currentCapacity = totalCapacity`, `available_status = "AVAILABLE"`, `successfulRuns = 0`.
    5. *Sub-function:* Forward the create (`PUT` with `expectedVersion = 0`) to the Coordinator Service.
    6. Generate and return a JWT containing the entity ID, role and `tokenVersion`.
*   **Steps involved (login):**
    1. *Sub-function:* Read the `email:{hash}` claim record to get the account ID, then read the account (two single-shard lookups).
    2. Verify the password against `passwordHash`.
    3. Generate and return a JWT. Subsequent requests read the entity directly by the ID in the token (single-shard lookup).

## FR02: Profile & Details Management
*   **Input:** Auth Token, Updated Details (e.g., new contact, new base location, push device token, volunteer `transportSeats`), Change Password Request (old + new password), Volunteer duty toggle (`UNAVAILABLE` ↔ on duty).
*   **Output:** 200 OK, Updated Schema Document.
*   **Steps involved:**
    1. Authenticate and authorize the request.
    2. Retrieve existing document via Coordinator (`GET /internal/data/{key}`).
    3. Merge updated fields. If location is updated, recalculate the geohash and update `value.location` and `indexes.geoCell`. The key never changes, so the record stays on its shard and all references to it remain valid.
    4. On password change, verify the old password, store the new hash, and increment `tokenVersion` (revoking older tokens).
    5. If a volunteer toggles duty, set `available_status` to `UNAVAILABLE`, or back to the derived value (`AVAILABLE` if `currentCapacity > 0`, else `OCCUPIED`), and mirror it into `indexes.status`.
    6. *Sub-function:* Execute conditional `PUT` to Coordinator with `expectedVersion` for optimistic concurrency. On `409 Conflict`, re-read and re-apply the change.

## FR03: Issue Emergency Request (User)
*   **Input:** `type`, `quantityRequired`, `measuringMetric`, `location` (lat, lng), `details`, and `destination` (lat, lng) for `TRANSPORT`.
*   **Output:** 201 Created (or 202 Accepted, see step 6), `request_id`, `delivery_otp` (shown to the user; they present it at drop-off or check-in).
*   **Steps involved:**
    1. *Sub-function:* Calculate the geohash from coordinates (used as `geoCell`); look up the type's `mode`; normalise the quantity to the canonical unit. Reject `TRANSPORT` without a `destination`.
    2. Generate unique `request_id` (format: `request:{uuid[0:8]}:{uuid}`, so requests are spread over shards by ID hash) and `delivery_otp`, and construct the Request schema with `status="PENDING"`, `matchAttempts=0`.
    3. Wrap in standard base wrapper (`indexes.collection="request"`).
    4. *Sub-function:* Route `PUT` (`expectedVersion = 0`) to Coordinator.
    5. *Sub-function:* Publish `{request_id, type, geoCell}` to the `requests.exchange` with routing key `request.created` (persistent message, publisher confirms).
    6. Return `201` once both the write and the publish are confirmed. If the publish still fails after retries, return `202 Accepted`: the request is saved, and the maintenance loop (FR18) publishes it shortly.

## FR04: Register Resource Inventory (Organisation)
*   **Input:** `org_id`, `type` (`WATER`, `FOOD`, `MEDICINE`, `SHELTER`), `is_mobile`, `location` (lat, lng), `totalQuantity`, `measuringMetric`.
*   **Output:** 201 Created, `resource_id`.
*   **Steps involved:**
    1. *Sub-function:* Calculate the geohash (`homeCell` and `geoCell`); normalise the quantity to the canonical unit.
    2. Generate `resource_id` (format: `resource:{homeCell}:{uuid}`).
    3. Construct Resource schema with `status="AVAILABLE"`, `quantityAvailable=totalQuantity`, `reservations={}`.
    4. Route `PUT` (`expectedVersion = 0`) to Coordinator.
    5. Organisations may later set a resource to `INACTIVE` / back to active, or update a mobile resource's location (updates `geoCell` only, per FR02 rules). Existing reservations on an `INACTIVE` resource are still honoured.
    6. Organisations can list their own resources (`GET /resources`, optionally filtered by `status` or `type`) and view one (`GET /resources/{id}`), including stock left and current reservations. Resources are spread over shards by location, so the list is a scatter-gather query on `indexes.provider_org_id`; if a shard is down the list is returned marked `partial`.

## FR05: Asynchronous Resource Matching (System - Matching Service)
*   **Input:** Message from the `matching.requests` queue (bound to `requests.exchange` with key `request.created`).
*   **Output:** Updated DB Records, Messages to `notification.exchange`.
*   **Delivery guarantees:** Manual acknowledgement with a bounded prefetch; a message is only acked after all writes for it are complete, so RabbitMQ's at-least-once delivery may redeliver it. Every step below is therefore idempotent.
*   **Steps involved:**
    1. Consume message from queue.
    2. Read the Request. If `status` is anything other than `PENDING` or `MATCHING`, ack and drop (duplicate or stale delivery). If `status="MATCHING"`, a previous attempt crashed mid-way: resume from step 7 using the recorded plan.
    3. *Search radius:* Every attempt widens the ring size `k` from 1 (3×3 cells, ≈15 km block) up to `MAX_SEARCH_RING` (default 4: 9×9 cells, ≈45 km), one ring at a time, and stops at the first ring that yields a complete plan. Nearby help is always preferred, and help further away is found in the same attempt rather than minutes later.
       *Sub-function (resources, `DELIVERY`/`DIRECT`):* Query Coordinator (`POST /internal/query`, FR15) for resources with `indexes.type=request.type`, `indexes.status="AVAILABLE"`, `indexes.geoCell $in` ring `k` around the request. Mobile resources are additionally searched over ring `k+1`. Rank by haversine distance.
        * `DELIVERY`: greedily pick the nearest resources (at most 3) until `quantityRequired` is covered.
        * `DIRECT`: pick the nearest single resource with `quantityAvailable ≥ quantityRequired` (a family is not split across shelters).
    4. *Sub-function (volunteer, `DELIVERY`/`SERVICE`):* Query volunteers around the point they must reach first: ring `k` around the first pickup resource (`DELIVERY`) or around the request location (`SERVICE`). Filters: `indexes.status="AVAILABLE"` and
        * `DELIVERY`: `indexes.currentCapacity ≥ volunteerLoad`;
        * `SERVICE`: `indexes.transportSeats ≥ quantityRequired`, and the volunteer must be idle (`currentCapacity = totalCapacity`).
       Exclude `rejected_volunteer_ids` and volunteers whose `current_location` is stale (offline). Pick the nearest.
    5. If any required part (resources or volunteer) is missing, go to step 10.
    6. Record the match intent: conditional `PUT` on the Request (`expectedVersion` from step 2) setting `status="MATCHING"`, `allocations`, `assigned_volunteer_id`, `volunteerLoad`, and (for `DELIVERY`) a new `pickup_otp`.
    7. Reserve each resource with a conditional `PUT`: if `reservations[request_id]` is absent, add it and deduct `quantity` from `quantityAvailable` (status `DEPLETED` at 0). On a lost race or insufficient quantity, go to step 10.
    8. Reserve the volunteer with a conditional `PUT`: if `request_id` is not in `active_request_ids`, add it, deduct `volunteerLoad` from `currentCapacity`, and re-derive `available_status`. On failure, go to step 10.
    9. Finalise the Request: `status="MATCHED"`, `matchedAt`. Only the consumer whose write made this change publishes the assignment events (FR06), then acks.
    10. *Compensation (no match / reservation failed):* Release every reservation made in steps 7–8, reset the Request to `status="PENDING"` (clearing the plan), and increment `matchAttempts`.
        * If the request has been searching for less than 2 hours (`matchingSince`), publish it to the retry queue for its attempt count, and ack. The queues are `matching.retry.30s`, `.2m` or `.5m`; each has a message TTL and dead-letters back to `requests.exchange` / `request.created`. If this attempt moved the search to a larger ring, notify the user that the search area has widened.
        * Otherwise set `status="UNFULFILLED"`, notify the user, and ack.
*   **Error handling:**
    *   If storage is unavailable, the message goes to `matching.retry.30s` without counting a match attempt.
    *   Any other unexpected error increments an `x-errors` header and re-queues through `matching.retry.30s`. After 5 errors the message is parked in `matching.dead` for inspection.
    *   If a re-queue publish fails, the original message is nacked with requeue rather than acked, so it is never lost.

## FR06: Real-Time Task Notification (System - Notification Service)
*   **Input:** Events from `notification.exchange` (Topic), routing key `notify.{recipientType}.{recipientId}`.
*   **Output:** SSE push, or a mobile push notification when the recipient is offline.
*   **Steps involved:**
    1. When a client opens an SSE connection, the Notification Service replica holding it binds its own queue to `notify.{recipientType}.{recipientId}`; the binding is removed when the connection closes. The replica immediately sends a `resync` event, and the client re-reads its current state (FR16). Events are hints; the request records are the source of truth, so an event lost in transit (e.g. a replica crash) never leaves a client with wrong state.
    2. On a match, the Matching Service publishes:
        * `DELIVERY` / `SERVICE`, to the volunteer: `request_id`, pickup and drop-off locations (or destination), and for `DELIVERY` the `pickup_otp`;
        * `DELIVERY`, to each providing organisation: `request_id`, allocated quantity, volunteer details (no OTP);
        * `DIRECT`, to the shelter organisation: `request_id` and the number of beds held;
        * to the user: match confirmation plus volunteer details, or the shelter's location for `DIRECT`.
    3. The replica holding the matching binding streams the JSON payload over the open SSE connection.
    4. If no replica is bound (the recipient is offline), RabbitMQ routes the message to the exchange's alternate exchange `notification.unrouted` → durable `notification.push` queue. Exactly one Notification Service replica (competing consumers) sends the fallback push notification to the recipient's `pushToken`, so each event triggers at most one push. OTPs are never included in push payloads; the volunteer reads `pickup_otp` in the app (FR16).
*   **Steps involved (stream ticket, `POST /events/ticket {scope}`):**
    1. Authenticate with the normal JWT.
    2. Check that the scope fits the role: `events` for anyone, `gps` for volunteers, `tracking:{request_id}` for users, who must also own the request.
    3. Return a signed ticket (`aud: "stream"`, the scope, `tokenVersion`, 30 s expiry).

## FR07: Accept, Reject or Abandon Task (Volunteer)
*   **Input:** `request_id`, `action` (ACCEPT / REJECT / ABANDON).
*   **Output:** 200 OK.
*   **Steps involved:**
    1. Validate that the caller is the request's `assigned_volunteer_id`.
    2. ACCEPT (request must be `MATCHED`): conditional `PUT` setting `status="ACCEPTED"`, `acceptedAt`. The volunteer's `available_status` is derived from remaining capacity, so a volunteer with spare capacity keeps receiving matches.
    3. REJECT (request must be `MATCHED`) or ABANDON (request must be `ACCEPTED` with no allocation picked up yet) → *Sub-function: unassign and requeue*:
        * Conditional `PUT` moving the Request to `status="REQUEUING"` and adding the volunteer to `rejected_volunteer_ids`. From this point any concurrent pickup or cancel is refused, so stock cannot be released while it is being handed over.
        * Release the volunteer reservation and every resource reservation in `allocations` (idempotent).
        * Reset the Request to `status="PENDING"` and clear the plan.
        * Publish the Request to `requests.exchange` / `request.created` for re-matching, and notify the user, the volunteer, and any organisations that were expecting a pickup. A request left in `REQUEUING` by a crash is finished by FR18.
    4. Once any goods have been picked up, the task can no longer be abandoned; it must be delivered. Overdue deliveries are flagged by FR18.

## FR08: Start of Fulfilment (Organisation / Volunteer)
*   **FR08a: Verify Pickup OTP (`DELIVERY`, Organisation)**
    *   **Input:** `request_id`, `resource_id`, `pickup_otp` (read out by the volunteer).
    *   **Output:** 200 OK, updated statuses.
    *   **Steps involved:**
        1. The volunteer arrives at the resource and shows the `pickup_otp` received in FR06; the organisation enters it.
        2. Request Service validates that the request is `ACCEPTED` or `IN_TRANSIT`, that the caller owns `resource_id`, and that `pickup_otp` matches (subject to the OTP lockout).
        3. Update the Request first (conditional on it still being `ACCEPTED`/`IN_TRANSIT`): set `pickedUpAt` on the matching allocation. When every allocation has been picked up, set `status="IN_TRANSIT"` and `inTransitAt`. Once a pickup is recorded, unassign and cancel are refused.
        4. Update the Resource: remove `reservations[request_id]` (also on a retried call). The quantity was already deducted from `quantityAvailable` at match time (FR05), so it is not deducted again.
        5. *Sub-function:* Notify the user that the volunteer is en route.
*   **FR08b: Start Trip (`SERVICE`, Volunteer)**
    *   **Input:** `request_id`, `pickup_otp` (read out by the passenger: no organisation is present to confirm the handover, so the passenger's code proves the driver actually picked them up).
    *   **Steps involved:**
        1. Validate that the request is `ACCEPTED` and the caller is the assigned volunteer (`IN_TRANSIT` already: a retry, return it).
        2. Validate `pickup_otp` (subject to the OTP lock, like every code).
        3. Set `status="IN_TRANSIT"`, `inTransitAt`, and notify the user.

## FR09: Live Location Tracking (System - Notification Service)
*   **Input:** WebSocket JSON frames `(request_id?, current_lat, current_lng)` from the Volunteer App: rapid frames while on a task, and one frame every 60 s while on duty and idle (`request_id` empty).
*   **Output:** SSE stream to the User App, plus a throttled location snapshot in the volunteer record.
*   **Steps involved:**
    1. Notification Service receives coordinate frame over Volunteer's persistent WebSocket.
    2. *Sub-function:* If the frame names one of the volunteer's active requests, publish it to the `live_tracking.exchange` Topic Exchange (routing key: `tracking.{request_id}`, non-persistent).
    3. The Notification Service replica holding the User's SSE connection for that request (bound to `tracking.{request_id}`) consumes the frame.
    4. Push coordinates over SSE to the User's live map UI. Live frames never touch the database.
    5. *Sub-function:* For every frame (task or idle), at most once every 60 seconds per volunteer, the receiving replica writes a snapshot to `value.current_location` (with `reportedAt`) and `indexes.geoCell` via the Coordinator. Proximity matching (FR05) therefore always sees a position at most a minute old for online volunteers, and treats volunteers silent for 15 minutes as offline.

## FR10: Complete Request
*   **FR10a: Verify Delivery OTP (`DELIVERY` / `SERVICE`, Volunteer)**
    *   **Input:** `request_id`, `delivery_otp` (read out by the user).
    *   **Output:** 200 OK, Task Completed.
    *   **Steps involved:**
        1. At drop-off the user shows the `delivery_otp` received in FR03; the volunteer submits it to the Request Service.
        2. Validate that the request is `IN_TRANSIT`, that the caller is `assigned_volunteer_id`, and that `delivery_otp` matches (subject to the OTP lockout).
        3. Update the Request: `status="COMPLETED"`, `completedAt`, `releasePending=true`.
        4. *Sub-function (settle):* Update the Volunteer: remove from `active_request_ids`, restore `volunteerLoad` to `currentCapacity`, increment `successfulRuns`, and re-derive `available_status` (unless it is `UNAVAILABLE`). Then clear `releasePending`. If the service crashes in between, a retry or FR18 finishes the settlement.
        5. *Sub-function:* Notify the user that the request is completed.
*   **FR10b: Shelter Check-In (`DIRECT`, Organisation)**
    *   **Input:** `request_id`, `delivery_otp` (shown by the user on arrival).
    *   **Steps involved:**
        1. Validate that the request is `MATCHED`, that the caller owns the allocated resource, and that `delivery_otp` matches.
        2. Set the allocation's `pickedUpAt` (checked in), `status="COMPLETED"`, `completedAt`, `releasePending=true`.
        3. *Sub-function (settle):* Consume the reservation (remove `reservations[request_id]`; the beds stay deducted), clear `releasePending`, and notify the user.

## FR11: Storage Node Registry, Heartbeat & Election (System - Coordinator)
*   **Input:** `POST /internal/nodes/register` and `POST /internal/nodes/heartbeat`. Each contains `nodeId`, `shardId`, `address` (stable StatefulSet DNS name and port), and the node's freshness (`term`, `consistentUpTo`; see `SCHEMA.md` → Storage-Node Metadata).
*   **Output:** 200 OK with the node's assigned role and state.
*   **Steps involved:**
    1. On startup a Storage Node registers. The Coordinator adds it to its in-memory registry (`Map<NodeID, {shardId, address, role, state, lastSeen, term, consistentUpTo}>`).
        * If its shard has a live primary, the node joins as a replica in state `SYNCING` (FR14).
        * Otherwise (Coordinator startup, or every node of the shard down) it waits in state `PENDING` while the shard holds an **election**.
    2. *Election:* The election closes once all expected nodes of the shard (`NODES_PER_SHARD`) have registered, or after `ELECTION_TIMEOUT` (60 s).
        * Only nodes whose `term` is at least the shard's last acknowledged term are eligible. Such a node is guaranteed to hold every acknowledged write (FR13).
        * The eligible node with the highest (`term`, `consistentUpTo`) becomes primary, and the others sync from it.
        * If no eligible node has registered, the shard stays unavailable (`503`) rather than serving stale data, until an eligible node returns or an operator forces an election (accepting possible loss).
        * After a Coordinator restart the last acknowledged term is unknown. The highest term among registered nodes is used instead, which is why the election waits for all expected nodes.
    3. The node then sends a heartbeat every 5 s; the Coordinator updates `lastSeen` and the node's freshness.
    4. *Sub-function:* A node that misses 3 consecutive heartbeats is marked `DOWN` (kept in the registry, not deleted), excluded from routing, and the shard's term is raised. If it was the primary, failover runs (FR13).
    5. If a heartbeat arrives from a node the Coordinator does not know (e.g. after a Coordinator restart), or from a node already marked `DOWN`, the Coordinator answers `404`, and the node re-registers and resyncs. While a shard has no primary, the Coordinator returns `503` for that shard's data operations.

## FR12: Shard Routing (System - Coordinator)
*   **Input:** API HTTP request destined for storage (e.g., `PUT /internal/data/resource:tdr1y:3f2a...` or `PUT /internal/data/request:3f2a9c1e:3f2a9c1e-...`), authenticated with the internal service token.
*   **Output:** Proxied HTTP Response from the targeted Storage Node.
*   **Steps involved:**
    1. Extract storage key (`_id`) from URI.
    2. Extract the routing token, the middle segment of the key: the `homeCell` for resources and organisations (e.g., `tdr1y`), or the ID prefix for requests, volunteers and users (e.g., `3f2a9c1e`). The Coordinator does not need to know which scheme a collection uses.
    3. *Sub-function:* Execute `crc32(routingToken) mod 3` to determine the shard. A stable hash such as CRC32 is used (not a language's built-in, per-process randomised hash) so routing is identical across Coordinator restarts.
        * Geohash-sharded collections: all resources/organisations created in the same cell live on the same shard. Neighbouring cells generally map to different shards.
        * ID-hashed collections: records are spread uniformly regardless of location. Proximity queries over them therefore always use FR15.
    4. Look up the shard's `ACTIVE` nodes in the registry. If none are reachable, return `503 Service Unavailable`.
    5. Reads (`GET`) go to the primary, falling back to any `ACTIVE` replica.
    6. Writes (`PUT`/`DELETE`) follow FR13.
    7. Return the node's response to the calling Microservice.

## FR13: Replicated Writes, Terms & Failover (System - Coordinator)
*   **Input:** A routed write from FR12, or a primary marked `DOWN` by FR11.
*   **Output:** Write acknowledged once it is durable on the primary and every live replica.
*   **Steps involved:**
    1. Every write carries the shard's current `term`. A node that is not syncing persists a higher term before applying the write.
    2. The write (with `expectedVersion`) is sent to the shard's primary, the only node that evaluates optimistic concurrency. A version mismatch returns `409 Conflict` to the caller.
    3. On success the primary returns the new record (with its new `version`/`updatedAt`). The Coordinator synchronously forwards that exact record to every `ACTIVE` and `SYNCING` replica as a replication write. Replicas apply it if its `version` is greater than or equal to their stored version. Replays are harmless, and the primary's copy always overwrites a divergent copy with the same version.
    4. If a replica fails to apply the write, it is marked `DOWN` (it will resync, FR14). Before acknowledging, the Coordinator raises the shard term and pushes the new term to the primary and the remaining `ACTIVE` replicas. If that push fails on the primary, the write is answered `503` instead of being acknowledged.
    5. The Coordinator records the term of each acknowledged write as the shard's last acknowledged term. Invariant: every node holding that term (or higher) holds every acknowledged write.
    6. *Failover:* When a primary is marked `DOWN` and an `ACTIVE` replica exists, the Coordinator raises the term and promotes the replica with the highest `consistentUpTo`. `ACTIVE` replicas hold every acknowledged write, so nothing acknowledged is lost. If no `ACTIVE` replica exists, the shard holds an election (FR11), which only accepts a node that holds every acknowledged write.

## FR14: Node Recovery & Data Synchronisation (System - Coordinator)
*   **Input:** A previously `DOWN` (or new) node registering for a shard that already has a primary.
*   **Output:** The node becomes an `ACTIVE` replica holding the shard's full, current data.
*   **Steps involved:**
    1. The node registers (FR11) and is told it is `SYNCING`. It marks itself `syncing` and freezes `consistentUpTo` at its pre-sync value (if it was already syncing when it crashed, the older frozen value is kept). It receives new replicated writes from now on (FR13 step 3), but does not serve reads and does not raise its term.
    2. The sync window starts at `since = consistentUpTo − 30 s`; the overlap absorbs clock skew between primaries. If `consistentUpTo` is older than the tombstone retention period (7 days), deletions may have been purged, so the node is wiped and fully copied (`since = epoch`).
    3. The Coordinator streams `GET /internal/sync?since={since}` from the primary, which returns every record (including tombstones) with `updatedAt >= since`, and replays each one to the recovering node as a replication write.
    4. *Repair:* The Coordinator also lists the keys the recovering node itself changed in the window. Any key the primary did not send in step 3 is a write the node accepted (e.g. as a failing primary) that was never acknowledged or replicated. It is overwritten with the primary's copy, or deleted if the primary has none, using a conditional write on the node's current version so that a newer replicated write is never clobbered.
    5. The Coordinator sends `sync-complete` with the current shard term. The node clears `syncing` and persists the term, and is marked `ACTIVE`, becoming eligible for reads and failover. A node that was formerly primary always rejoins as a replica.

## FR15: Scatter-Gather Query (System - Coordinator)
*   **Input:** `POST /internal/query` with a filter on `indexes.*` fields and/or the wrapper `updatedAt` (equality, `$in`, `$gt`/`$gte`/`$lt`), a per-shard `limit`, and an optional `homeCells` hint (meaningful only for the geohash-sharded collections). Tombstoned records are excluded.
*   **Output:** Merged list of matching wrapper documents, plus `partial` and `truncated` flags.
*   **Steps involved:**
    1. If the filter pins `indexes.homeCell` for a geohash-sharded collection (or a hint is given), compute the set of shards those cells hash to; otherwise target all 3 shards.
    2. Send the query in parallel to one readable node per target shard (primary preferred, replica fallback).
    3. Merge the results (up to `limit` per shard) and return them.
        * `partial: true` if a target shard had no readable node.
        * `truncated: true` if any shard hit `limit`, so the result may not contain every match. Callers rank results themselves (e.g. by distance) and log truncation.

## FR16: View Request & Volunteer Tasks (User / Volunteer / Organisation)
*   **Input:** Auth Token; `request_id` (view one request), or none (the user's own requests, or the volunteer's task list).
*   **Output:** 200 OK with a role-filtered view of the request(s).
*   **Steps involved:**
    1. Read the Request via the Coordinator (single-shard lookup).
    2. Authorise the caller: the requesting user, the assigned volunteer, or an organisation owning one of the allocated resources. Anyone else gets `403`.
    3. Return the request without OTPs, except: the user sees `delivery_otp` (and, for `SERVICE`, `pickup_otp`), and for `DELIVERY` the assigned volunteer sees `pickup_otp`.
       Every view also carries the assigned volunteer's `{name, contact}`; the assigned volunteer's view adds `pickups` (each allocation with the resource's location and the organisation's name and contact), so the apps never read other records.
    4. For the volunteer task list, read the volunteer's `active_request_ids` and return the view of each request.
    5. For the user's own requests, query every shard on `indexes.user_id` (requests are spread by ID hash), returned with `partial` / `truncated` flags like any scatter-gather query.
    6. For an organisation's handover list, query its resources on `indexes.provider_org_id`; every entry still in a resource's `reservations` is a pending pickup (deliveries) or booking (shelters). Return each with the quantity, whether it can be confirmed yet, and the collecting volunteer's name and contact, never an OTP.
    7. For an organisation's past handovers, read each of its resources' `handover_log` (written when stock is handed over or beds are taken) and return them newest first, with the request's current status and the volunteer's name. For a volunteer's past tasks, read their `past_request_ids` (tasks they accepted that were completed or cancelled) and return each request's view.

## FR17: Cancel or Retry Request (User)
*   **Input:** `request_id`, `action` (CANCEL / RETRY).
*   **Output:** 200 OK.
*   **Steps involved:**
    1. Validate that the caller owns the request.
    2. CANCEL: allowed in `PENDING`, `MATCHED`, `ACCEPTED` (before any pickup) and `UNFULFILLED`. While `MATCHING` or `REQUEUING`, return `409` and let the client retry in a moment.
        * Conditional `PUT` setting `status="CANCELLED"`, `cancelledAt`, and `releasePending=true` (keeping `allocations` so they can be released).
        * Settle the reservations (release stock and volunteer), then clear `releasePending`. If the service crashes in between, the maintenance loop (FR18) finishes it.
        * Notify the assigned volunteer and affected organisations.
    3. RETRY: allowed in `UNFULFILLED`. Reset to `status="PENDING"`, `matchAttempts=0`, `matchingSince=now` (a fresh 2-hour window starting from the smallest radius), and publish to `request.created`.

## FR18: Request Maintenance Loop (System - Request Service)
*   **Input:** Timer, every 60 s, in every Request Service replica. All actions are conditional writes, so concurrent runs are harmless; only the replica whose write changed the state sends notifications.
*   **Steps involved:**
    1. **Lost publish:** `PENDING` requests not updated for 10 minutes (longer than the longest retry delay) are republished to `request.created`. This is also how requests created or requeued during a RabbitMQ outage get matched once it recovers.
    1a. **Interrupted unassignment:** `REQUEUING` requests not updated for 1 minute have their reservations released and are reset to `PENDING` and republished (completing FR07 step 3).
    2. **Acceptance timeout:** `MATCHED` (`DELIVERY`/`SERVICE`) requests whose `matchedAt` is older than 10 minutes are unassigned and requeued as if the volunteer had rejected them (FR07).
    3. **Pickup timeout:** `ACCEPTED` requests whose `acceptedAt` is older than 2 hours and that have no pickups are unassigned and requeued (abandonment).
    4. **Overdue delivery:** `IN_TRANSIT` requests whose `inTransitAt` is older than 6 hours are flagged `overdue=true`, and the user and volunteer are notified. Goods are already in the volunteer's hands, so the request is not reassigned.
    5. **Check-in timeout:** `MATCHED` `DIRECT` requests whose `matchedAt` is older than 12 hours are cancelled (beds released) and the user is notified.
    6. **Pending settlements:** `CANCELLED` or `COMPLETED` requests with `releasePending=true` (queried via `indexes.releasePending`) and not updated for 1 minute have their reservations settled and the flag cleared.

## FR19: Forgot Password (Any account)
*   **Input:** Email; then the 6-digit code from the email; then a reset token and the new password.
*   **Output:** 202 Accepted (code requested), 200 OK with a reset token (code verified), 200 OK with a new auth token and ID (password set).
*   **Steps involved:**
    1. *Sub-function:* Look up the account through its `email:{hash}` claim. For an unknown email, answer exactly as for a known one (202 / "invalid or expired code"), so the flow does not reveal who has an account.
    2. Generate a 6-digit code, store only its bcrypt hash on the account with an expiry (10 min), an attempt counter and the send time, and email the code over SMTP. A new code can be requested at most once a minute; it replaces the old one.
    3. On verify, compare the code against the hash. A wrong code counts an attempt; the 5th wrong attempt cancels the code. The right code is used up and exchanged for a short-lived reset token (JWT, `aud: "reset"`, 10 min, carrying the account's `tokenVersion` and no role, so no service accepts it as a login token).
    4. On reset, check the token and that the account's `tokenVersion` still matches it, set the new `passwordHash`, and increment `tokenVersion`. This makes the reset token single-use and revokes every older login token. Return a fresh login token.
