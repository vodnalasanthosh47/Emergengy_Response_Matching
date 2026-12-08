# Database Schema Documentation

This document outlines the schema structures for the distributed emergency resource matching system. All records are stored in a single MongoDB collection (`records`) using a standard base wrapper, with domain-specific schemas stored within the `value` field.

## Storage Keys & Geo Cells

Every record's storage key (`_id`) follows the format `{collection}:{routingToken}:{uuid}`. The Coordinator routes on the middle segment only (`crc32(routingToken) mod 3`); what that segment holds depends on the collection:

| Collection | Sharding | Routing token | Example key |
|---|---|---|---|
| `resource`, `organisation` | **Geohash** | `homeCell` | `resource:tdr1y:3f2a…` |
| `request`, `volunteer`, `user` | **ID hash** | first 8 hex chars of the record's own UUID | `request:3f2a9c1e:3f2a9c1e-…` |
| `email` (claims, §6) | Email hash | first 8 hex chars of `sha256(email)` | `email:9b1c04de:9b1c04de…` |

- **Geohash-sharded collections:** resources and organisations are mostly stationary and few in number. Keeping them by region gives a readable demo of geographic distribution ("warehouses in region X live on shard Y"), and lets stationary-resource searches skip shards that own none of the searched cells.
- **ID-hashed collections:** requests are read by ID and arrive in bursts from one disaster area. Volunteers move and write a location snapshot every minute. Users are only ever read by ID. Hashing their IDs spreads that load evenly over the three shards, so a disaster in one region does not overload one shard. Proximity searches over these collections filter on `indexes.geoCell` and always reach all shards (FR15).

- **`homeCell`** *(resources and organisations only)*: Geohash (precision 5, ≈ 4.9 km × 4.9 km) of the entity's location **at creation time**. It is embedded in the key and is **immutable**.
- **`place`** *(optional, in any `location` or `destination`)*: the name the person chose for the point (e.g. `"Malleshwaram, Bengaluru"`, at most 200 characters), so screens show a name without a geocoder lookup. Left out when no real name was chosen.
- **`geoCell`** *(every geo entity)*: Geohash (precision 5) of the entity's **current** location. It is a searchable attribute only and may change freely (e.g. a volunteer moving, an organisation updating its base) without moving the record between shards.

Keys never change, whichever scheme is used, so references between records (`assigned_volunteer_id`, `active_request_ids`, etc.) stay valid forever.

## Base Database Wrapper
*Applies to all documents in the single `records` collection.*

- **`_id`**: String representing the unique storage key (format above). Equal to the entity's `*_id` field inside `value`.
- **`value`**: Embedded document containing the entity-specific domain schema (defined below). This is the source of truth.
- **`indexes`**: Embedded document of **scalar** (string, number or boolean) attributes copied from `value` to support queries. Indexes are written in the same single-document write as `value`, so they can never diverge from it. Supported query operators: equality, `$in`, `$gt` / `$gte` / `$lt` (numeric).
- **`version`**: Int64 used for optimistic concurrency, incremented on every successful write. Replication writes from the primary are applied when their version is greater than or equal to the stored one, so the primary's copy always wins.
- **`updatedAt`**: UTC date with millisecond precision recording the last successful write. This is the only `updatedAt` in the record; API responses expose it to clients.
- **`deleted`**: Optional boolean. Deletes are stored as tombstones (`deleted: true`, `value: null`) so they replicate and sync like any other write. Reads and queries treat tombstones as absent. Creating a key over a tombstone is allowed and continues its version sequence. Tombstones older than `TOMBSTONE_TTL` (7 days) are purged.

### Index fields per collection

| Collection | Index fields |
|---|---|
| `request` | `collection`, `geoCell`, `type`, `item` (medicines only), `status`, `releasePending` (boolean), `checkoutPending` (boolean), `user_id` |
| `resource` | `collection`, `homeCell`, `geoCell`, `type`, `item` (medicines only), `status`, `quantityAvailable` (number), `provider_org_id` |
| `volunteer` | `collection`, `geoCell` (from `current_location`, else `location`), `status` (mirrors `available_status`), `currentCapacity` (number), `transportSeats` (number) |
| `organisation` | `collection`, `homeCell`, `geoCell` |
| `user` | `collection`, `geoCell` |
| `email` | `collection` |

---

## Request Types & Fulfilment Modes

Each request type has a fixed fulfilment mode, a canonical unit, and (for deliveries) a load factor that converts the quantity into kilograms carried by a volunteer. All quantities are normalised to the canonical unit at the API boundary.

| Type | Mode | Canonical unit | Load per unit | Who is matched |
|---|---|---|---|---|
| `WATER` | `DELIVERY` | L | 1.0 kg | resource(s) + volunteer |
| `FOOD` | `DELIVERY` | kg | 1.0 kg | resource(s) + volunteer |
| `MEDICINE` | `DELIVERY` | units | 0.1 kg | resource(s) + volunteer |
| `SHELTER` | `DIRECT` | beds | — | one resource (the user travels there) |
| `TRANSPORT` | `SERVICE` | seats | — | one volunteer with a vehicle |

- **`DELIVERY`**: a volunteer collects goods from one or more resources and delivers them to the user.
- **`DIRECT`**: beds are reserved at a single shelter; the user goes there and the organisation checks them in.
- **`SERVICE`**: a volunteer with enough `transportSeats` drives the user to their `destination`. A transport task occupies the volunteer's full carrying capacity.

**Medicines name an item.** A `MEDICINE` request or resource must name one entry of the fixed medicine list (`catalogue/medicines.json` in the Resource and Request services, served at `GET /catalogue/medicines`): about 830 medicines and medical supplies, based on the WHO Model List and India's National List of Essential Medicines. Matching only offers stock of the same entry, so a request for insulin is never sent paracetamol. Other types must not name an item.

---

## Domain Schemas (Stored inside `value`)

### 1. Request Schema
*Used when `indexes.collection` = "request"*

- **`request_id`**: String representing the unique request identifier (`request:{uuid[0:8]}:{uuid}`, ID-hash sharded).
- **`user_id`**: String identifying the requester.
- **`type`**: String from the type table above.
- **`item`** / **`itemName`**: `MEDICINE` only. The medicine's catalogue id (what matching filters on) and its name as shown to people, e.g. `"paracetamol-500-mg-tablet"` / `"Paracetamol 500 mg tablet"`.
- **`mode`**: String (`DELIVERY` / `DIRECT` / `SERVICE`) copied from the type table at creation.
- **`quantityRequired`**: Float or integer indicating the amount needed, in the canonical unit.
- **`measuringMetric`**: String holding the canonical unit.
- **`location`**: Object containing `lat` (float), `lng` (float), and `geoCell` (string). Drop-off point (`DELIVERY`), pickup point (`SERVICE`), or the user's current position (`DIRECT`).
- **`destination`**: Object `{lat, lng}`, required for `SERVICE`, null otherwise.
- **`timeOfRequest`**: ISO-8601 string representing the creation time.
- **`matchedAt`**, **`acceptedAt`**, **`inTransitAt`**, **`completedAt`**, **`cancelledAt`**: ISO-8601 strings recording each lifecycle transition (null until reached).
- **`status`**: String restricted to the Request lifecycle below.
- **`allocations`**: List of objects `{resource_id, quantity, pickedUpAt}` describing how much is reserved from each resource. Empty for `SERVICE`; exactly one entry for `DIRECT`. `pickedUpAt` is null until the goods are handed over: the pickup OTP is verified (`DELIVERY`), or the user checks in (`DIRECT`). When reservations are settled, handed-over allocations are consumed and the rest are released.
- **`assigned_volunteer_id`**: String containing the ID of the allocated volunteer (null for `DIRECT`).
- **`volunteerLoad`**: Number of capacity units reserved on the volunteer (`DELIVERY`: `quantityRequired × loadPerUnit`; `SERVICE`: the volunteer's `totalCapacity`; `DIRECT`: 0). Releases restore exactly this amount.
- **`rejected_volunteer_ids`**: List of volunteer IDs that rejected, abandoned or timed out on this request; excluded from re-matching.
- **`matchAttempts`**: Integer counting unsuccessful matching attempts. It selects the search radius and the retry delay: attempts 0–2 search a ≈15 km block and retry after 30 s; 3–5 search ≈25 km and retry after 2 min; 6+ search ≈35 km and retry after 5 min.
- **`matchingSince`**: ISO-8601 string. When the current search began (creation, or the user's retry). The request becomes `UNFULFILLED` once it has been searching for 2 hours without a match.
- **`needsRide`** / **`ride_request_id`** *(`DIRECT`)* and **`booking_request_id`** *(`SERVICE`)*: a shelter booking can ask for a ride there. Once its bed is held, the Request Service's ride linker creates a linked `TRANSPORT` request (key derived from the booking's, so never twice): from the guest's `location` to the shelter's, one seat per bed. Cancelling or lapsing the booking cancels the ride (unless already under way); the booking's check-in clock waits while the ride is open and starts when it ends.
- **`checkedOutAt`** / **`checkoutPending`**: `DIRECT` only. When the guest left the shelter (`POST /requests/{id}/checkout`), and true until their beds are back in the shelter's stock (the maintenance loop finishes an interrupted return).
- **`releasePending`**: Boolean. True while a `CANCELLED` or `COMPLETED` request still has reservations to settle: release unused stock, consume handed-over stock, free the volunteer. Cleared once settled; the maintenance loop finishes any settlement interrupted by a crash.
- **`overdue`**: Boolean. Set when an `IN_TRANSIT` request exceeds its expected duration.
- **`details`**: List of maps containing key-value pairs for any additional specific details.
- **`pickup_otp`**: String (fixed-length numeric, leading zeros preserved), new for every match. `DELIVERY`: shown to the volunteer and verified by the organisation at each pickup. `SERVICE`: shown to the passenger, who gives it to the driver to start the trip. Not used for `DIRECT`.
- **`delivery_otp`**: String (fixed-length numeric) shown to the requesting user. The volunteer verifies it at drop-off (`DELIVERY`, `SERVICE`); the organisation verifies it at check-in (`DIRECT`).
- **`otpFailures`**, **`otpLockedUntil`**: Integer and ISO-8601 string. After 5 wrong OTP attempts on a request, OTP verification for that request is locked for 15 minutes.

OTP fields are never returned by generic read APIs; each OTP is only shown to the party that must present it (FR16). OTPs stop being accepted once the request leaves the states in which they are checked.

#### Request lifecycle (`status`)

| Status | Meaning |
|---|---|
| `PENDING` | Waiting to be matched (initial state; also after a rejection, abandonment, timeout or user retry). |
| `MATCHING` | Matching Service has recorded a match intent and is reserving resources/volunteer. |
| `MATCHED` | Reservations held. `DELIVERY`/`SERVICE`: awaiting volunteer acceptance. `DIRECT`: awaiting check-in. |
| `REQUEUING` | The volunteer is being unassigned (reject, abandon, timeout). Pickups and cancels are refused while reservations are released; then the request returns to `PENDING`. |
| `ACCEPTED` | Volunteer accepted; heading to pickup. |
| `IN_TRANSIT` | `DELIVERY`: all allocations picked up. `SERVICE`: trip started. |
| `COMPLETED` | Delivery OTP verified (or check-in done for `DIRECT`). |
| `UNFULFILLED` | No match found within the 2-hour search window. The user may retry. |
| `CANCELLED` | Cancelled by the user, or a `DIRECT` reservation expired unused. |

Transitions by mode:

- `DELIVERY`: `PENDING → MATCHING → MATCHED → ACCEPTED → IN_TRANSIT → COMPLETED`
- `SERVICE`: `PENDING → MATCHING → MATCHED → ACCEPTED → IN_TRANSIT → COMPLETED`
- `DIRECT`: `PENDING → MATCHING → MATCHED → COMPLETED`

Common transitions:

- `MATCHING → PENDING`: reservation failed or no match.
- `MATCHED → REQUEUING → PENDING`: volunteer rejected, or the acceptance timeout fired.
- `ACCEPTED → REQUEUING → PENDING`: volunteer abandoned, or the pickup timeout fired; only before any pickup.
- `PENDING → UNFULFILLED`: 2-hour search window exhausted.
- `UNFULFILLED → PENDING`: the user retries.
- `PENDING | MATCHED | ACCEPTED (no pickups) | UNFULFILLED → CANCELLED`: the user cancels.
- `MATCHED (DIRECT) → CANCELLED`: the check-in timeout fired.

### 2. Resource Schema
*Used when `indexes.collection` = "resource"*

- **`resource_id`**: String representing the unique resource identifier (`resource:{homeCell}:{uuid}`, geohash sharded).
- **`provider_org_id`**: String identifying the providing organization.
- **`type`**: String from the type table (`WATER`, `FOOD`, `MEDICINE`, `SHELTER`).
- **`item`** / **`itemName`**: `MEDICINE` only, as for requests.
- **`is_mobile`**: Boolean indicating if this is a stationary location (e.g., warehouse) or mobile asset (e.g., water truck). Mobile resources are searched over a wider radius during matching.
- **`location`**: Object containing `lat` (float), `lng` (float), and `geoCell` (string).
- **`totalQuantity`**: Float or integer indicating total capacity, in the canonical unit.
- **`quantityAvailable`**: Float or integer indicating remaining unreserved quantity.
- **`removedAt`**: When the organisation removed the resource (`DELETE /resources/{id}`, allowed only with no `reservations` and no `occupants`). It is then `INACTIVE`, never matched, and hidden from the inventory; the record stays so its `handover_log` keeps the organisation's history.
- **`occupants`**: Shelters only. Map of `request_id → beds` for guests checked in and not yet out. Check-in moves the entry here from `reservations` (the beds stay taken); check-out (by the guest, or by the shelter for a guest who left: `GET /handovers/guests` lists them) removes it and adds the beds back to `quantityAvailable`, once.
- **`reservations`**: Map of `request_id → quantity` currently reserved (not yet picked up or checked in) against this resource. Makes reservation and release idempotent.
- **`handover_log`**: List of past handovers from this resource, oldest first, at most 100: `{request_id, quantity, at}`. Appended in the same write that consumes the reservation (pickup or check-in), so each handover is logged exactly once.
- **`measuringMetric`**: String holding the canonical unit.
- **`status`**: String restricted to `AVAILABLE` (`quantityAvailable > 0`), `DEPLETED` (`quantityAvailable = 0`), or `INACTIVE` (manually disabled by the organisation).
- **`createdAt`**: ISO-8601 string representing creation time.

### 3. Volunteer Schema
*Used when `indexes.collection` = "volunteer"*

- **`volunteer_id`**: String representing the unique volunteer identifier (`volunteer:{uuid[0:8]}:{uuid}`, ID-hash sharded).
- **`name`**: String containing the volunteer's name.
- **`email`**: String used as the login identifier (unique).
- **`passwordHash`**: String containing the salted password hash (never returned by APIs).
- **`tokenVersion`**: Integer embedded in issued JWTs; incremented on password change to revoke older tokens.
- **`passwordReset`**: Optional object, present only while a forgot-password code is outstanding: `codeHash` (bcrypt of the emailed 6-digit code), `expiresAt`, `attempts` (wrong guesses so far) and `sentAt` (ISO-8601). Never returned by APIs; removed once the code is used or used up.
- **`pushToken`**: Optional string holding the device token used for fallback push notifications (set via FR02).
- **`contact`**: String containing contact information.
- **`location`**: Object containing `lat` (float), `lng` (float), and `geoCell` (string) for the static base.
- **`current_location`**: Object containing `lat`, `lng`, `geoCell` and `reportedAt` (ISO-8601). The volunteer app reports its position every 60 s while on duty (and continuously during tasks). The Notification Service persists it at most once per 60 s, and its `geoCell` is mirrored to `indexes.geoCell`. If `reportedAt` is older than `LOCATION_STALE` (15 min), the volunteer is treated as offline and skipped by matching. A volunteer who has never reported is matched from `location`.
- **`totalCapacity`**: Float or integer: the maximum load the volunteer can carry, in kg.
- **`currentCapacity`**: Float or integer: remaining load (`totalCapacity` minus the `volunteerLoad` of all active requests).
- **`transportSeats`**: Integer: passenger seats available in the volunteer's vehicle (0 if none). Required for `SERVICE` matches.
- **`available_status`**: String restricted to `AVAILABLE`, `OCCUPIED`, or `UNAVAILABLE`. `UNAVAILABLE` is set manually by the volunteer (off duty). Otherwise it is derived: `AVAILABLE` if `currentCapacity > 0`, else `OCCUPIED`.
- **`active_request_ids`**: List of strings containing the IDs of requests currently assigned to this volunteer.
- **`successfulRuns`**: Integer representing the number of successful task completions.
- **`past_request_ids`**: List of the requests this volunteer accepted that have ended (completed or cancelled), newest first, at most 50. Written in the same write that releases the volunteer. Unaccepted offers, rejections and unassignments are not included.
- **`createdAt`**: ISO-8601 string representing creation time.

### 4. Organisation Schema
*Used when `indexes.collection` = "organisation"*

- **`org_id`**: String representing the unique organization identifier (`organisation:{homeCell}:{uuid}`, geohash sharded).
- **`name`**: String containing the organization's name.
- **`email`**: String used as the login identifier (unique).
- **`passwordHash`**: String containing the salted password hash (never returned by APIs).
- **`tokenVersion`**: Integer embedded in issued JWTs; incremented on password change.
- **`passwordReset`**: Optional object, present only while a forgot-password code is outstanding: `codeHash` (bcrypt of the emailed 6-digit code), `expiresAt`, `attempts` (wrong guesses so far) and `sentAt` (ISO-8601). Never returned by APIs; removed once the code is used or used up.
- **`pushToken`**: Optional string holding the device token used for fallback push notifications (set via FR02).
- **`contact`**: String containing contact information.
- **`location`**: Object containing `lat` (float), `lng` (float), and `geoCell` (string).
- **`createdAt`**: ISO-8601 string representing creation time.

### 5. User Schema
*Used when `indexes.collection` = "user"*

- **`user_id`**: String representing the unique user identifier (`user:{uuid[0:8]}:{uuid}`, ID-hash sharded).
- **`name`**: String containing the user's name.
- **`email`**: String used as the login identifier (unique).
- **`passwordHash`**: String containing the salted password hash (never returned by APIs).
- **`tokenVersion`**: Integer embedded in issued JWTs; incremented on password change.
- **`passwordReset`**: Optional object, present only while a forgot-password code is outstanding: `codeHash` (bcrypt of the emailed 6-digit code), `expiresAt`, `attempts` (wrong guesses so far) and `sentAt` (ISO-8601). Never returned by APIs; removed once the code is used or used up.
- **`pushToken`**: Optional string holding the device token used for fallback push notifications (set via FR02).
- **`contact`**: String containing contact information.
- **`location`**: Object containing `lat` (float), `lng` (float), and `geoCell` (string) for the user's registered address.
- **`createdAt`**: ISO-8601 string representing creation time.

### 6. Email Claim Schema
*Used when `indexes.collection` = "email"*

Guarantees that each email belongs to one account, and lets login find an account with a single-shard read instead of a query across all shards. Key: `email:{h[0:8]}:{h}`, where `h = sha256(lowercase(email))`.

- **`email_key`**: String equal to the record key.
- **`accountId`**: String holding the `user_id`, `volunteer_id` or `org_id` that owns the email.
- **`claimedAt`**: ISO-8601 string. A claim whose account was never created (registration crashed) can be taken over after a timeout.

---

## Storage-Node Metadata (not in `records`)

Each storage node keeps one document in a separate local collection, `_meta` (`_id: "node"`). It is never replicated or routed.

- **`term`**: Int64. The highest shard term this node has persisted while it held complete data. It is raised by writes and term pushes from the Coordinator (FR13), but never while the node is syncing. Elections only consider nodes whose `term` is at least the last acknowledged term (FR11).
- **`syncing`**: Boolean. True while the node is catching up (FR14), so its data may have gaps.
- **`consistentUpTo`**: UTC date. While `syncing`, this is frozen at the point up to which the node is known to be complete. Otherwise the node reports its newest `updatedAt`. Used as the election tie-breaker and as the start of the next sync window.

All writes to `records` and `_meta` use a journaled write concern (`{w: 1, j: true}`), so an acknowledged write survives a crash.
