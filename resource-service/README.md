# Resource Service

Accounts, login, forgot password, profiles and resource inventory (plan items R1–R10). Spring Boot 4, Java 21.
Stateless: every record lives in the storage cluster and is reached through the Coordinator, so
any number of replicas can run behind the ingress.

## Layout

```
src/main/java/com/spe/resource/
  ResourceServiceApplication.java
  config/          typed settings (AppProperties), Coordinator RestClient, Clock, X-Request-Id filter
  controllers/     HTTP endpoints: parse, call a service, return JSON
  services/        the rules: AuthService, EmailClaimService, PasswordResetService, ProfileService, ResourceService
  services/mail/   Mailer (SMTP) for the reset code
  services/domain/ pure helpers: Geohash, Keys, Quantities
  repository/      StorageRepository (get/create/update/query with retries), CoordinatorApi (HTTP),
                   IndexBuilder (indexes from every value)
  security/        JWT issue/verify, reset tokens, SecurityConfig (who may call what), tokenVersion check
  models/          stored records (accounts, resources), request/response bodies, enums
  exceptions/      ApiException family and the global JSON error handler
src/test/java/...  unit tests, and end-to-end tests against a fake Coordinator
```

## Endpoints

| Method & path | Who | Purpose |
|---|---|---|
| `POST /auth/register` | anyone | `{userType, name, email, contact, password, lat, lng, totalCapacity?, transportSeats?}` → 201 `{id, token}`; 409 if the email is taken. `lat`/`lng` (the address) are required for every account and can be changed later with `PUT /me` |
| `POST /auth/login` | anyone | `{email, password}` → `{id, token}`; 401 (same message for unknown email and wrong password) |
| `POST /auth/password/forgot` | anyone | `{email}` → 202 always; emails a 6-digit code if the account exists (503 if the email cannot be sent) |
| `POST /auth/password/verify` | anyone | `{email, code}` → `{resetToken}`; 400 for a wrong or expired code (5 wrong → code cancelled) |
| `POST /auth/password/reset` | anyone with a reset token | `{resetToken, newPassword}` → `{id, token}`; logs out every other session |
| `GET /me` | any role | your account, without `passwordHash` / `tokenVersion` |
| `PUT /me` | any role | name, contact, pushToken, lat+lng; volunteers: transportSeats, totalCapacity; `oldPassword`+`newPassword` (returns a new token, revokes old ones) |
| `PUT /me/duty` | volunteer | `{onDuty}` → `{available_status}` |
| `POST /resources` | organisation | `{type, is_mobile, lat, lng, totalQuantity, measuringMetric}` → 201 |
| `GET /resources?status=&type=` | organisation | your resources → `{resources, partial, truncated}` |
| `GET /resources/{id}` | organisation (owner) | one resource |
| `PUT /resources/{id}` | organisation (owner) | `{active?, lat?, lng?}`; only mobile resources move |
| `GET /actuator/health/{liveness,readiness}` | anyone | Kubernetes probes |

Errors are always `{"error": "..."}`: 400 invalid input, 401 no/bad/revoked token, 403 wrong
role or not yours, 404, 409 conflict, 503 storage unavailable (retry later). Every response carries
`X-Request-Id` (kept from the request, or generated), which is also sent to the Coordinator and
appears in every log line.

## How it works

- **Storage:** `StorageRepository` is the only path to data. Updates are optimistic: read, change,
  write only if the version is unchanged, re-read and re-apply on a conflict (up to `CAS_RETRIES`).
  A change that is already present writes nothing, so every endpoint is safe to retry.
- **Unknown fields are kept:** the Matching, Request and Notification services also write accounts
  and resources; fields this service does not model are written back unchanged.
- **Email uniqueness:** one claim record per email at `email:{sha256 prefix}:{sha256}`; the first
  create wins. A claim whose account was never created is taken over after `EMAIL_CLAIM_STALE`.
- **Tokens:** HS256 JWT `{sub, role, tv}` signed with `JWT_SECRET` (shared by every service).
  A password change raises the account's `tokenVersion`; tokens with a lower `tv` get 401. Each
  replica caches the version for `TOKEN_CACHE_TTL`, so another replica may accept an old token for
  up to that long. Stream tickets (`aud: "stream"`) are refused here.
- **Forgot password:** only a bcrypt hash of the emailed code is stored (`passwordReset` on the
  account, 10 min, at most one new code a minute). The right code is exchanged for a reset token
  (`aud: "reset"`, no role claim, so it is never a login token) that carries the account's
  `tokenVersion`; setting the password raises it, so the token works once and old sessions end.
- **Keys never change:** organisations and resources are stored by the region they were created in
  (`homeCell`); moving them only changes `geoCell`.

## Configuration

| Variable | Default |
|---|---|
| `PORT` | `8082` |
| `COORDINATOR_URL` | `http://localhost:8080` |
| `INTERNAL_TOKEN` | `dev-token` (must match the Coordinator) |
| `COORDINATOR_TIMEOUT` | `5s` |
| `JWT_SECRET` | dev value; **at least 32 characters**, same in every service |
| `TOKEN_TTL` | `24h` |
| `TOKEN_CACHE_TTL` | `60s` |
| `CAS_RETRIES` | `5` |
| `RETRY_BACKOFF` | `100ms` (doubles per retry, max 2 s) |
| `QUERY_LIMIT` | `200` (per shard) |
| `EMAIL_CLAIM_STALE` | `5m` |
| `MAIL_HOST` / `MAIL_PORT` | `localhost` / `1025` (Mailpit for local runs) |
| `MAIL_USERNAME` / `MAIL_PASSWORD` / `MAIL_SMTP_AUTH` / `MAIL_STARTTLS` | empty / empty / `false` / `false` |
| `MAIL_FROM` | `ReliefLink <no-reply@relieflink.local>` |
| `RESET_CODE_TTL` / `RESET_MAX_ATTEMPTS` / `RESET_RESEND_AFTER` / `RESET_TOKEN_TTL` | `10m` / `5` / `60s` / `10m` |

Invalid settings stop startup with a message (e.g. a short `JWT_SECRET`). The Docker image logs
JSON (`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`); locally logs are plain text.

## Run

```bash
mvn spring-boot:run
curl localhost:8082/actuator/health
```

Needs a running Coordinator (and storage nodes) for anything beyond health.

## Test

```bash
mvn test
```

End-to-end tests run the whole app against `FakeCoordinator`, an in-process HTTP server with the
Coordinator's version checks, so no other service is needed.
