# Client

The ReliefLink web app for all three kinds of account: people who need help, volunteers and
organisations. React 19, TypeScript and Tailwind CSS 4, built with Vite. It works on phones and
laptops alike: a bottom tab bar on small screens, a sidebar from the `md` breakpoint (768 px).

## Layout

The code follows the layered structure from Martin Fowler's "Modularizing React Applications":
each layer only uses the layers below it.

```
src/
  pages/          one component per screen, grouped by role (auth, user, volunteer, organisation, shared);
                  it lays out components and wires them to a presentation hook, nothing more
  components/     reusable, stateless UI: Button, TextField, OtpInput, Dialog, MapView, AppShell, ...
  presentation/   view models (hooks per screen: useLogin, useForgotPassword, useRequestDetail,
                  useTask, useHandovers, ...), session and live-update providers, route guards
  services/       app logic with no UI: the session (token storage), geolocation, the live event
                  stream, live tracking, the volunteer's GPS reporting
  models/         domain objects and rules: EmergencyRequest (status labels, can it be cancelled),
                  VolunteerTask (what to do next), Resource, Handover, the request-type and unit table
  api/            the HTTP gateway (token, error messages) and one module per backend area;
                  returns the raw JSON shapes declared in dto.ts
  router.tsx      every screen and who may see it
```

## Screens

| Who | Path | Screen |
|---|---|---|
| anyone | `/`, `/login/:role`, `/register/:role`, `/forgot-password` | choose role, log in, register, reset password (email → 6-digit code → new password) |
| person | `/help`, `/my-requests`, `/my-requests/:id` | request help, your requests, live status with the delivery code |
| volunteer | `/volunteer`, `/volunteer/tasks/:id` | duty switch and tasks, one task (accept, pickups, deliver with the code) |
| organisation | `/org/inventory`, `/org/handovers` | resources (add, activate, deactivate), pickups and check-ins to confirm |
| all | `/profile` | details, password change, sign out |

No screen path starts with an API prefix (`/auth/`, `/me`, `/resources`, `/requests`, `/tasks`,
`/handovers`, `/events`, `/tracking`); nginx proxies those to the services, so a reload on
such a page would get JSON. `router.test.ts` checks this.

## Accessibility

- Every field has a visible label; hints and errors are linked with `aria-describedby`.
- Errors use `role="alert"`; live updates are announced politely (toasts).
- Focus is always visible; a "Skip to content" link starts each page; the dialog is a native
  `<dialog>` (focus trapped, Escape closes it).
- Choices are real radio groups; the duty switch is `role="switch"`; the code entry is one real
  input (paste and one-time-code autofill work) drawn as boxes.
- Maps are supplementary: every location is also given as text, with a link for directions.
- Touch targets are at least 44 px; motion is reduced when the system asks for it.

## Places

Locations are chosen the way cab apps do it: type and pick a suggestion, tap "Current location",
or drop a pin on the map. The backend only stores the point (lat, lng, geohash); the app shows
every point by name, cached per session. Search waits for a pause in typing, needs 3 characters,
and gives up after 6 s.

Names come from **Geoapify** (OpenStreetMap data, fast autocomplete, free for 3,000 lookups a day)
when `VITE_GEOAPIFY_KEY` is set: copy `.env.example` to `.env.local` and add the key, or pass it as
the `VITE_GEOAPIFY_KEY` build argument for the Docker image. The key ends up in the browser bundle
like any web map key, so restrict it to the app's address in the Geoapify dashboard. Without a key
the app uses **Nominatim**, OpenStreetMap's own geocoder (free, no key), kept to its limit of one
lookup a second; `VITE_NOMINATIM_URL` points it at a self-hosted Nominatim. Either way, a new
geocoder host must be added to `connect-src` in `security-headers.conf`.

A fixed resource is placed at the organisation's registered address unless they choose another;
a mobile resource (a truck) asks where it is now.

## Live updates

The app opens the Notification Service's event stream with a short-lived ticket
(`POST /events/ticket`, then `GET /events?ticket=…`) and re-reads the screen's data on every
event. Until that service is running, it re-reads every 20 s instead, so screens stay current
either way. The person's live map and the volunteer's GPS reporting use the same tickets.

## Run

```bash
npm install
npm run dev
```

The dev server proxies the API to the services the way the ingress does in production:
Resource Service on `localhost:8082`, Request Service on `8083`, Notification Service on `8085`.
Override with `RESOURCE_SERVICE_URL`, `REQUEST_SERVICE_URL` and `NOTIFICATION_SERVICE_URL`.

## Docker

```bash
docker build -t relieflink-client .
docker run -p 8080:8080 relieflink-client
```

A Node stage builds the app, then an unprivileged nginx (non-root, port 8080) serves it: hashed
assets are cached for a year, every other path falls back to `index.html` (client-side routing),
security headers and a Content-Security-Policy are set, and `/healthz` answers the probes.

The same nginx is the reverse proxy for the API, and the only way into the app: the ingress sends
everything to it, and it passes the API paths to the cluster-internal services (`resource-service`,
`request-service`, `notification-service`), with no buffering and long timeouts for the live
streams and the GPS WebSocket. The service names are resolved when nginx starts, so the image runs
in the cluster, next to those Services.

## Test and build

```bash
npm test
npm run typecheck
npm run build
```
