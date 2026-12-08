# Request Service

The life of an emergency request (plan items Q1–Q15): creation, the volunteer's answer, OTP
handovers, completion, cancellation, and a maintenance loop for timeouts and interrupted work.
Spring Boot 4, Java 21. Stateless: requests live in the storage cluster (through the
Coordinator); work for the Matching Service and status events go out over RabbitMQ.

## Layout

```
src/main/java/com/spe/request/
  RequestServiceApplication.java
  config/          typed settings (AppProperties), Coordinator RestClient, Clock, X-Request-Id filter
  controllers/     RequestController (user), TaskController (volunteer), HandoverController and
                   OrganisationController (organisation)
  services/        the flows, one class per actor or concern:
                     RequestCreationService (Q1)   RequestViewService (Q10 views, lists)
                     UserRequestService (Q8, Q9)   VolunteerTaskService (Q2, Q5, Q6)
                     HandoverService (Q4, Q7)      RequeueService (Q3, Q12)
                     SettlementService (C9, Q13)   ReservationService (C8)
                     OtpService (C7)               EventService (C6, Q11)
                     HandoverListService (Q15)
                     RequestStore (reads/writes requests; 404 for non-request keys)
  services/maintenance/  MaintenanceService (Q14 steps) and its scheduler
  services/domain/ pure helpers: Geohash, Keys, Quantities, Times, Numbers
  messaging/       MessagePublisher (RabbitMQ with publisher confirms), exchange names
  repository/      StorageRepository, CoordinatorApi, IndexBuilder (same as the Resource Service)
  security/        JWT checking, SecurityConfig (role rules), tokenVersion check
  models/          requests, slim resource/volunteer views, API bodies, enums
  exceptions/      ApiException family and the global JSON error handler
src/test/java/...  flow tests against a fake Coordinator, a recording broker and a movable clock
```

## Endpoints

| Method & path | Who | Purpose |
|---|---|---|
| `POST /requests` | user | `{type, quantityRequired, measuringMetric, lat, lng, details?, destination?}` → 201 `{request_id, delivery_otp}`, or 202 if saved while the broker is down |
| `GET /requests` | user | your requests → `{requests, partial, truncated}` |
| `GET /requests/{id}` | user, assigned volunteer, organisation involved | role-filtered view (each party sees only its own OTP) |
| `POST /requests/{id}/cancel` | user (owner) | until something is picked up; releases reservations |
| `POST /requests/{id}/retry` | user (owner) | UNFULFILLED → PENDING, fresh 2-hour search |
| `POST /requests/{id}/checkout` | user (owner) or the shelter's organisation | a checked-in guest leaves; the beds go back to the shelter |
| `GET /handovers/guests` | organisation | guests checked in at its shelters right now |

**Rides to shelters.** A `SHELTER` request with `"needsRide": true` gets a linked `TRANSPORT`
request once its bed is held: the ride linker (`ShelterRideService`, every `RIDES_INTERVAL`, 5 s)
creates it from the guest's location to the shelter, one seat per bed, and links the two
(`ride_request_id` / `booking_request_id`). From then on it is an ordinary ride (driver, the
passenger's pickup code, live tracking, arrival code); the shelter checks the guest in as usual.
Cancelling or lapsing the booking cancels the ride unless it is already under way (the linker also
cancels any ride left behind), cancelling only the ride keeps the bed, and the booking's 12-hour
check-in clock waits while the ride is open and starts when it ends.
| `GET /tasks` | volunteer | your active tasks |
| `GET /tasks/history` | volunteer | tasks you accepted that have ended (completed or cancelled), newest first |
| `POST /requests/{id}/respond` | assigned volunteer | `{action: ACCEPT \| REJECT \| ABANDON}` |
| `POST /requests/{id}/start` | assigned volunteer | TRANSPORT: `{pickup_otp}` (the passenger's code) starts the trip |
| `POST /requests/{id}/deliver` | assigned volunteer | `{delivery_otp}` (the user's code) → COMPLETED |
| `POST /requests/{id}/pickup` | organisation owning the resource | `{resource_id, pickup_otp}` (the volunteer's code) |
| `POST /requests/{id}/checkin` | shelter's organisation | `{delivery_otp}` → COMPLETED |
| `GET /handovers/history` | organisation | handovers already done at your resources, newest first (up to 100) |
| `GET /handovers` | organisation | pending pickups from, and shelter bookings at, your resources (with the volunteer's name and contact, never an OTP) → `{handovers, partial, truncated}` |

Errors are `{"error": "..."}`: 400 invalid input or wrong OTP, 401, 403, 404, 409 wrong state,
429 OTPs locked (5 wrong codes → 15 min), 503 storage unavailable.

## How it works

- **State machine** (`RequestStatus`): DELIVERY and TRANSPORT go PENDING → MATCHING → MATCHED →
  ACCEPTED → IN_TRANSIT → COMPLETED; SHELTER goes MATCHED → COMPLETED at check-in. Every transition
  is a version-checked update that refuses the wrong starting state, so concurrent actions (a
  cancel racing a pickup) cannot both win.
- **Reservations:** the Matching Service takes stock and volunteer capacity; this service gives
  them back (reject, abandon, timeout, cancel) or finalises them (pickup, check-in, delivery).
  The markers inside each record (`reservations[requestId]`, `active_request_ids`) make every
  release idempotent.
- **Order matters:** the request is changed first (REQUEUING, picked up, CANCELLED/COMPLETED with
  `releasePending`), then the resource and volunteer records. A crash in between is finished by
  the maintenance loop.
- **Messaging never fails a request:** a lost `request.created` is republished by the loop; a
  lost notification is fine (clients re-read state when their stream reconnects).
- **Maintenance loop** (every replica, `MAINTENANCE_INTERVAL` with jitter): republish lost
  PENDING requests, finish interrupted requeues and settlements, time out unaccepted offers
  (10 min) and un-picked-up tasks (2 h), flag overdue deliveries (6 h), expire unused shelter
  bookings (12 h).

## Configuration

| Variable | Default |
|---|---|
| `PORT` | `8083` |
| `COORDINATOR_URL` / `INTERNAL_TOKEN` | `http://localhost:8080` / `dev-token` |
| `JWT_SECRET` | dev value; same as the Resource Service |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` / `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `localhost` / `5672` / `guest` / `guest` |
| `DECLARE_EXCHANGES` | `false`; `true` creates the exchanges for local runs without the broker definitions |
| `PUBLISH_ATTEMPTS` / `PUBLISH_CONFIRM_TIMEOUT` | `3` / `2s` |
| `OTP_LENGTH` / `OTP_MAX_FAILURES` / `OTP_LOCK` | `6` / `5` / `15m` |
| `MAINTENANCE_ENABLED` / `MAINTENANCE_INTERVAL` | `true` / `60s` |
| `SWEEP_AGE` / `SETTLE_AGE` | `10m` / `1m` |
| `ACCEPT_TIMEOUT` / `PICKUP_TIMEOUT` / `DELIVERY_OVERDUE` / `CHECKIN_TIMEOUT` | `10m` / `2h` / `6h` / `12h` |
| `CAS_RETRIES`, `RETRY_BACKOFF`, `QUERY_LIMIT`, `TOKEN_CACHE_TTL`, `COORDINATOR_TIMEOUT` | as in the Resource Service |

RabbitMQ is left out of the readiness probe on purpose: during a broker outage the service keeps
accepting requests.

## Run

```bash
DECLARE_EXCHANGES=true mvn spring-boot:run
curl localhost:8083/actuator/health
```

## Test

```bash
mvn test
```
